package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.tencent.rtmp.TXLiveBase
import com.tencent.rtmp.TXLiveBaseListener
import com.tencent.trtc.TRTCCloud
import com.trtc.uikit.livekit.common.download.VerifiedFileDownload
import com.trtc.uikit.livekit.common.theme.LiveToast
import com.trtc.uikit.livekit.voicelounge.VoiceLoungeCallbackList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL

/**
 * AI 变声（沿用 LiteAV 的 `setAIVoiceChanger`，使用已校验的远端模型）。
 *
 * 启用条件：
 * 1. 先用 [TXLiveBase.setLicence] 设置 License（本类首次调用时自动完成）；
 * 2. 传入解压前的模型 zip 绝对路径 + 模型版本号；
 * 3. 通过 [TRTCCloud.callExperimentalAPI] 下发 JSON。
 *
 * 诊断日志统一使用 tag [TAG]，`adb logcat -s AIVoiceChanger` 即可过滤。
 */
object VoiceChangerAIEngine {
    private const val TAG = "AIVoiceChanger"

    private const val MODEL_URL = "https://liteav.sdk.qcloud.com/app/res/aivc/aivc_model.zip"
    private const val CONFIG_URL = "https://liteav.sdk.qcloud.com/app/res/aivc/config.json"
    private const val MODEL_DIRECTORY = "aivc"
    private const val CACHED_CONFIG_FILE = "config.json"
    private const val MAX_CONFIG_BYTES = 4096
    private const val MAX_ATTEMPTS = 4
    private val md5Pattern = Regex("[0-9a-fA-F]{32}")

    internal sealed interface ModelState {
        data object Idle : ModelState
        data object CheckingCache : ModelState
        data class Downloading(val progress: Int) : ModelState
        data object Ready : ModelState
        data object Failed : ModelState
    }

    private data class ModelConfig(val version: Int, val md5: String)
    private data class Model(val file: File, val version: Int)
    private data class PendingVoice(
        val owner: Any, val roleId: String, val card: Boolean, val successTip: String?,
        val canApply: (() -> Boolean)?, val onUnsupported: (() -> Unit)?, val onApplied: (() -> Unit)?,
        val onFailed: (() -> Unit)?,
    )

    private val modelScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _modelState = MutableStateFlow<ModelState>(ModelState.Idle)
    internal val modelState = _modelState.asStateFlow()
    private var model: Model? = null

    /** LiteAV License（AI 变声能力需要 License 放开）。如需替换成自己的，改这两个常量即可。 */
    private const val LICENCE_URL = ""
    private const val LICENCE_KEY = ""

    /** 角色 id → SDK 音色名（产品给定清单）。未命中的角色回落到关闭变声。 */
    private val TIMBRES = mapOf(
        "linmingyuan" to "1female_lzl",
        "nanzhubo" to "1female_cherrybiluo",
        "sajiaonv" to "sajiaonv",
        "nvdaxuesheng" to "nvdaxuesheng",
        "dashu" to "dashu",
        "badaozongcai" to "gaolengxuezhang",
        "luolimeimei" to "luolimeimei",
        "aojiaonaigou" to "aojiaonaigou",
    )

    private const val FAILED_TIP = "AI 变声开启失败，请稍后再试"

    /** 同一次失败只提示一次，避免切角色时连续弹 toast。 */
    private const val TIP_INTERVAL_MS = 3_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastTipAt = 0L

    /**
     * 本机确认跑不动 AI 模型（SDK 回了性能不足）。一旦置位本进程不再尝试下发，
     * UI 侧据此把 AI 变声入口置灰，避免「提示不支持却还能点试用」的矛盾态。
     */
    var unsupported = false
        private set

    /** 当前 SDK 的门槛：`cpu_score < 43` 的机型不支持 AI 变声。 */
    private const val MIN_SUPPORTED_CPU_SCORE = 43
    private const val DEVICE_SCORE_PAYLOAD = """{"api":"queryDeviceScore","params":{}}"""
    private var deviceScoreChecked = false

    internal val unsupportedChanges = VoiceLoungeCallbackList()
    private var licenceApplied = false
    private var licenceLoaded = false
    private var licencePending = false
    private var pendingVoice: PendingVoice? = null
    private var activeOwner: Any? = null
    private val defaultOwner = Any()

    /** 该角色是否有对应的真实 AI 音色。 */
    fun hasTimbre(roleId: String): Boolean = TIMBRES.containsKey(roleId)

    fun apply(context: Context, roleId: String?) = apply(context, defaultOwner, roleId)

    fun reset(context: Context) = reset(context, defaultOwner)

    /**
     * 首次调用时同步查一次设备分并按进程缓存。
     *
     * `setAIVoiceChanger` 在性能不足时不一定回错误码，所以这里用隐藏接口 `queryDeviceScore` 主动判一次：
     * 有效分数低于 [MIN_SUPPORTED_CPU_SCORE] 即置 [unsupported]，与 SDK 内部的 CPU 门槛保持一致。
     * `0` 是 SDK 查分失败时可能返回的值，解析失败同理，都不置灰。
     */
    internal fun ensureDeviceScore(context: Context) {
        if (deviceScoreChecked) return
        deviceScoreChecked = true
        val response = runCatching {
            TRTCCloud.sharedInstance(context.applicationContext).callExperimentalAPI(DEVICE_SCORE_PAYLOAD)
        }.getOrNull()
        val score = response?.trim()?.toIntOrNull()
        Log.i(TAG, "queryDeviceScore response=$response score=$score")
        if (score == null || score <= 0 || score >= MIN_SUPPORTED_CPU_SCORE || unsupported) return
        unsupported = true
        // 等本次应用完成状态提交再回退；监听随底栏生命周期解绑。
        mainHandler.post { unsupportedChanges.send() }
    }

    /** 应用 AI 变声。只有魔音卡允许在模型未就绪时排队。 */
    internal fun apply(
        context: Context, owner: Any, roleId: String?, card: Boolean = false, successTip: String? = null,
        canApply: (() -> Boolean)? = null, onUnsupported: (() -> Unit)? = null, onApplied: (() -> Unit)? = null,
        onFailed: (() -> Unit)? = null,
    ) {
        val app = context.applicationContext
        ensureDeviceScore(app)
        if (roleId == null || !hasTimbre(roleId)) {
            reset(context, owner)
            onFailed?.invoke()
            return
        }
        if (unsupported || (model?.file?.isFile != true && !card)) {
            onFailed?.invoke()
            return
        }
        pendingVoice = PendingVoice(
            owner, roleId, card, successTip, canApply, if (card) null else onUnsupported, onApplied, onFailed,
        )
        if (model?.file?.isFile != true) ensureModel(app)
        applyLicenceIfNeeded(app)
        applyPendingVoice(app)
    }

    internal fun cancelPendingApplication(owner: Any) {
        if (pendingVoice?.owner === owner) pendingVoice = null
    }

    /** 清掉此房间未完成的应用；旧房间释放不覆盖新房间已启用的变声。 */
    internal fun reset(context: Context, owner: Any) {
        cancelPendingApplication(owner)
        if (activeOwner !== owner) return
        activeOwner = null
        model?.let { send(context.applicationContext, null, it, silent = true) }
    }

    private fun applyPendingVoice(context: Context) {
        if (licencePending) return
        val pending = pendingVoice ?: return
        val current = model?.takeIf { it.file.isFile }
        if (current == null && pending.card) return
        pendingVoice = null
        if (pending.canApply?.invoke() == false) return
        val didApply = current != null && !unsupported && send(context, pending.roleId, current, pending.card)
        if (didApply) {
            activeOwner = pending.owner
            pending.onApplied?.invoke()
            pending.successTip?.let { LiveToast.showScoped(context, it) }
        } else {
            if (unsupported) pending.onUnsupported?.invoke()
            pending.onFailed?.invoke()
        }
    }

    /**
     * 让耳返走「软件 + 含音效」路径，使 AI 变声能进入耳返回放。
     *
     * 耳返的开关 / 音量统一走引擎 `AudioEffectStore`；此处只补一个 include-effects 开关：
     * 支持硬件耳返的机型（如 vivo）默认用硬件耳返，麦克风在硬件里直接回灌，**不经过软件变声链**，
     * 本地只能听到原声。打开本开关后 SDK 改用软件耳返并把音效（含 AI 变声）混入，试听才听得到变声。
     *
     * 对应底层 config `enable_software_ear_monitoring_include_effects`。
     */
    fun setEarMonitorIncludeEffects(context: Context, include: Boolean) {
        val params = JSONObject().put("includeEffects", include)
        val payload = JSONObject().put("api", "enableEarMonitoringEffect").put("params", params).toString()
        val ret = runCatching {
            TRTCCloud.sharedInstance(context.applicationContext).callExperimentalAPI(payload)
        }
        Log.i(TAG, "enableEarMonitoringEffect include=$include ret=${ret.getOrElse { "EXCEPTION $it" }}")
    }

    private fun send(context: Context, roleId: String?, model: Model, silent: Boolean): Boolean {
        val name = roleId?.let { TIMBRES[it] } ?: "none"
        val params = JSONObject().put("name", name).put("version", model.version).put("path", model.file.absolutePath)
        val payload = JSONObject().put("api", "setAIVoiceChanger").put("params", params).toString()
        val ret = runCatching { TRTCCloud.sharedInstance(context).callExperimentalAPI(payload) }
        Log.i(
            TAG, "setAIVoiceChanger role=$roleId licenceLoaded=$licenceLoaded ret=${ret.getOrElse { "EXCEPTION $it" }}"
        )
        if (roleId == null) return false
        return checkResult(context, ret.getOrNull(), silent, ret.exceptionOrNull())
    }

    /**
     * `setAIVoiceChanger` 成功时不回错误体（`ret` 为空串），只有失败才带非零 `errorCode`。
     * 因此只有「可解析且 `errorCode` 非零」或调用本身抛异常才算失败，其余一律按成功处理；
     * 设备性能不足改由 [ensureDeviceScore] 预先判定，这里的描述嗅探只作兜底。
     */
    private fun checkResult(context: Context, ret: String?, silent: Boolean, error: Throwable? = null): Boolean {
        val response = if (error == null) {
            ret?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        } else {
            Log.e(TAG, "setAIVoiceChanger threw", error)
            null
        }
        val code = if (error == null) response?.optInt("errorCode", 0) ?: 0 else -1
        if (code == 0) {
            Log.i(TAG, "setAIVoiceChanger ok ret=$ret")
            return true
        }
        val desc = response?.optString("errorDesc").orEmpty()
        Log.e(TAG, "setAIVoiceChanger failed code=$code desc=$desc")
        val lower = desc.lowercase().replace("performence", "performance")
        val deviceUnsupported = ("cpu" in lower || "performance" in lower) && listOf(
            "too low", "low performance", "insufficient", "not support", "not meet"
        ).any { it in lower }
        if (deviceUnsupported) {
            unsupported = true
            // 等本次应用完成状态提交再回退；监听随底栏生命周期解绑。
            mainHandler.post { unsupportedChanges.send() }
            return false
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!silent && (lastTipAt == 0L || now - lastTipAt >= TIP_INTERVAL_MS)) {
            lastTipAt = now
            LiveToast.show(context, FAILED_TIP, LiveToast.Style.WARNING)
        }
        return false
    }

    private fun applyLicenceIfNeeded(context: Context) {
        if (licenceApplied) return
        licenceApplied = true
        licencePending = true
        TXLiveBase.setListener(object : TXLiveBaseListener() {
            override fun onLicenceLoaded(result: Int, reason: String?) {
                Log.i(TAG, "onLicenceLoaded result=$result reason=$reason")
                mainHandler.post { onLicenceResult(context, result) }
            }
        })
        Log.i(TAG, "setLicence url=$LICENCE_URL sdk=${TXLiveBase.getSDKVersionStr()}")
        TXLiveBase.getInstance().setLicence(context, LICENCE_URL, LICENCE_KEY)
        mainHandler.postDelayed({ logLicenceInfo(context) }, 3000)
    }

    private fun onLicenceResult(context: Context, result: Int) {
        licencePending = false
        licenceLoaded = result == 0
        logLicenceInfo(context)
        applyPendingVoice(context)
    }

    private fun logLicenceInfo(context: Context) {
        val info = runCatching { TXLiveBase.getInstance().getLicenceInfo(context) }.getOrNull()
        Log.i(TAG, "licenceInfo=$info")
    }

    /** 主线程并发请求共用同一次下载。关闭面板仅解绑 UI，后台结果可以留作全局缓存。 */
    internal fun ensureModel(context: Context) {
        val app = context.applicationContext
        ensureDeviceScore(app)
        val state = _modelState.value
        if (unsupported || model?.file?.isFile == true || state == ModelState.CheckingCache || state is ModelState.Downloading) return
        model = null
        _modelState.value = ModelState.CheckingCache
        applyLicenceIfNeeded(app)
        modelScope.launch {
            val ready = withContext(Dispatchers.IO) { loadModel(app) }
            model = ready
            if (ready == null) pendingVoice = null
            _modelState.value = if (ready == null) ModelState.Failed else ModelState.Ready
            if (ready != null) applyPendingVoice(app)
        }
    }

    private suspend fun loadModel(context: Context): Model? {
        val directory = File(context.filesDir, MODEL_DIRECTORY)
        val configFile = File(directory, CACHED_CONFIG_FILE)
        runCatching {
            if (configFile.isFile && configFile.length() in 1L..MAX_CONFIG_BYTES.toLong()) {
                val config = parseConfig(configFile.readText())
                val file = zipFile(directory, config)
                if (VerifiedFileDownload.matches(file, config.md5)) return Model(file, config.version)
            }
        }.onFailure { Log.w(TAG, "Ignoring invalid cached model", it) }
        repeat(MAX_ATTEMPTS) { attempt ->
            _modelState.value = ModelState.Downloading(0)
            try {
                return downloadModel(directory, configFile)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Model download failed (${attempt + 1}/$MAX_ATTEMPTS)", error)
            }
            if (attempt + 1 < MAX_ATTEMPTS) delay(300L * (attempt + 1))
        }
        return null
    }

    private fun downloadModel(directory: File, configFile: File): Model {
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Could not create model directory")
        val text = VerifiedFileDownload.readText(URL(CONFIG_URL), MAX_CONFIG_BYTES)
        val config = parseConfig(text)
        val file = zipFile(directory, config)
        if (!VerifiedFileDownload.matches(file, config.md5)) {
            VerifiedFileDownload.download(URL(MODEL_URL), file, config.md5) {
                _modelState.value = ModelState.Downloading(it)
            }
        }
        // 只有 ZIP 校验通过后才提交离线元数据；旧元数据始终指向完整文件。
        val temp = File.createTempFile("config-", ".part", directory)
        try {
            temp.outputStream().use { output ->
                output.write(text.toByteArray())
                output.fd.sync()
            }
            if (!temp.renameTo(configFile)) throw IOException("Could not publish model config")
        } finally {
            temp.delete()
        }
        return Model(file, config.version)
    }

    private fun parseConfig(text: String): ModelConfig {
        val json = JSONObject(text)
        val version = json.getInt("version")
        val md5 = json.getString("md5")
        require(version > 0 && md5Pattern.matches(md5)) { "Invalid model config" }
        return ModelConfig(version, md5.lowercase())
    }

    private fun zipFile(directory: File, config: ModelConfig): File =
        File(directory, "aivc-${config.version}-${config.md5}.zip")
}
