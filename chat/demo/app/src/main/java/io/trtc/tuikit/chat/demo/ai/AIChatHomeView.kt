package io.trtc.tuikit.chat.demo.ai

import android.content.Context
import android.widget.FrameLayout
import io.trtc.tuikit.chat.app.R
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIAssistantAgentLoader
import io.trtc.tuikit.chat.uikit.components.aiassistant.AIAssistantHandoffStatusLoader
import io.trtc.tuikit.chat.uikit.pages.AIAssistantPageView
import io.trtc.tuikit.chat.uikit.pages.AIAssistantTrialPrompt

/**
 * 体验 Demo 的 AI tab：AI 文字会话页。
 * 标题下拉切换内置助手或自定义 AI 助手，不提供语音通话入口。
 */
class AIChatHomeView(context: Context) : FrameLayout(context) {

    private val page = AIAssistantPageView(context)
    private val agentPicker = AIAgentPicker(context) { page.onPageVisible() }

    init {
        page.setup(
            // 页面只拿到下拉菜单选中的那一个助手；切换后通过 onPageVisible 重新拉取。
            agentLoader = AIAssistantAgentLoader { onResult ->
                SupportAgentCatalog.fetch { agents ->
                    onResult(agents)
                    showQuickStartGuideIfNeeded()
                }
            },
            handoffStatusLoader = AIAssistantHandoffStatusLoader(SupportAgentCatalog::fetchHandoffStatus),
            trialPrompt = AIAssistantTrialPrompt(
                quickQuestions = resources.getStringArray(R.array.demo_ai_quick_questions).toList(),
                quickQuestionsForAgent = { agent -> AIAgentProfile.of(context, agent).quickQuestions },
                showCallButton = false,
                onTitleClick = { anchor -> agentPicker.show(anchor) },
            ),
        )
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun onPageVisible() {
        page.onPageVisible()
    }

    /** 自有应用还没有可对话的助手时，每次进程只自动弹一次快速体验引导。 */
    private fun showQuickStartGuideIfNeeded() {
        if (quickStartGuideShown || !isAttachedToWindow) {
            return
        }
        if (QuickStartGuideDialog.showIfNeeded(context)) {
            quickStartGuideShown = true
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        agentPicker.dismiss()
    }

    private companion object {
        /** 本次进程内已自动弹过快速体验引导。 */
        var quickStartGuideShown = false
    }
}
