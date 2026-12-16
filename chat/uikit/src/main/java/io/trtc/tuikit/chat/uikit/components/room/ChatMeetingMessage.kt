package io.trtc.tuikit.chat.uikit.components.room

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.common.ConversationIDUtil
import java.io.StringReader
import java.util.UUID

public data class ChatMeetingMessage(
    @field:SerializedName("businessID") val businessID: String,
    @field:SerializedName("version") val version: Int,
    @field:SerializedName("meetingID") val meetingID: String,
    @field:SerializedName("roomID") val roomID: String,
    @field:SerializedName("conversationID") val conversationID: String,
    @field:SerializedName("creatorID") val creatorID: String,
    @field:SerializedName("creatorName") val creatorName: String,
    @field:SerializedName("title") val title: String,
    @field:SerializedName("createdAt") val createdAt: Double,
    @field:SerializedName("attendeeIDs") val attendeeIDs: List<String>? = null,
) {
    public val valid: Boolean
        get() = version == 1 && businessID in setOf(INVITATION_ID, ENDED_ID)
            && ChatMeetingJson.validRoom(meetingID, roomID)
            && (hasGroupContext || (directPeerID != null && attendeeIDs == null))
            && ChatMeetingJson.bounded(conversationID, MAX_JSON_BYTES)
            && creatorID.isNotEmpty() && ChatMeetingJson.bounded(creatorID, 256)
            && ChatMeetingJson.bounded(creatorName, MAX_JSON_BYTES)
            && title.isNotEmpty() && title.codePointCount(0, title.length) <= 512
            && createdAt.isFinite() && createdAt > 0

    internal val hasGroupContext: Boolean get() = ConversationIDUtil.groupIdOrNull(conversationID) != null
    internal val directPeerID: String? get() = meetingDirectPeerID(conversationID)

    internal fun localDirectInvitation(senderID: String, recipientID: String, localUserID: String): ChatMeetingMessage? =
        if (businessID == INVITATION_ID) localDirectMessage(senderID, recipientID, localUserID) else null

    private fun localDirectMessage(senderID: String, recipientID: String, localUserID: String): ChatMeetingMessage? {
        if (!valid || directPeerID != recipientID || senderID != creatorID || senderID == recipientID) return null
        val peer = when (localUserID) {
            senderID -> recipientID
            recipientID -> senderID
            else -> return null
        }
        return copy(conversationID = ConversationIDUtil.fromUser(peer))
    }

    internal fun localDirectIMInvitation(senderID: String, sdkPeerID: String, isSelf: Boolean, localUserID: String): ChatMeetingMessage? =
        if (businessID == INVITATION_ID) localDirectIMMessage(senderID, sdkPeerID, isSelf, localUserID) else null

    internal fun localDirectIMEndNotice(senderID: String, sdkPeerID: String, isSelf: Boolean, localUserID: String): ChatMeetingMessage? =
        if (businessID == ENDED_ID) localDirectIMMessage(senderID, sdkPeerID, isSelf, localUserID) else null

    private fun localDirectIMMessage(senderID: String, sdkPeerID: String, isSelf: Boolean, localUserID: String): ChatMeetingMessage? {
        if (localUserID.isEmpty() || sdkPeerID == localUserID) return null
        if (isSelf) {
            if (senderID != localUserID) return null
            return localDirectMessage(senderID, sdkPeerID, localUserID)
        }
        if (senderID != sdkPeerID) return null
        return localDirectMessage(senderID, localUserID, localUserID)
    }

    internal fun conflictsWith(other: ChatMeetingMessage): Boolean = roomID == other.roomID &&
        conversationID.isNotEmpty() && other.conversationID.isNotEmpty() &&
        (conversationID != other.conversationID || (directPeerID != null && creatorID != other.creatorID))

    public fun encoded(): String = ChatMeetingJson.gson.toJson(this)

    public fun refreshedInvitation(): ChatMeetingMessage = copy(createdAt = System.currentTimeMillis() / 1000.0)

    public fun endNotice(attendees: List<String> = emptyList()): ChatMeetingMessage {
        val ids = attendees.filter { it.isNotEmpty() && ChatMeetingJson.bounded(it, 256) }.distinct()
        val notice = copy(businessID = ENDED_ID, attendeeIDs = ids.takeIf { it.isNotEmpty() })
        return if (ChatMeetingJson.bounded(notice.encoded(), MAX_JSON_BYTES)) notice else notice.copy(attendeeIDs = null)
    }

    public companion object {
        public const val INVITATION_ID: String = "demo.meeting.invitation"
        public const val ENDED_ID: String = "demo.meeting.ended"
        public const val invitationID: String = INVITATION_ID
        public const val endedID: String = ENDED_ID
        private const val MAX_JSON_BYTES = 12 * 1024

        public fun create(
            conversationID: String,
            creatorID: String,
            creatorName: String,
            context: Context
        ): ChatMeetingMessage {
            val identifier = UUID.randomUUID().toString()
            return ChatMeetingMessage(
                INVITATION_ID, 1, identifier, "chat_" + identifier.replace("-", ""),
                conversationID, creatorID, creatorName,
                context.getString(R.string.demo_meeting_title_format, creatorName),
                System.currentTimeMillis() / 1000.0
            )
        }

        public fun decode(json: String?): ChatMeetingMessage? {
            val objectValue = ChatMeetingJson.parse(json, MAX_JSON_BYTES) ?: return null
            return runCatching {
                ChatMeetingMessage(
                    ChatMeetingJson.string(objectValue, "businessID"),
                    ChatMeetingJson.integer(objectValue, "version"),
                    ChatMeetingJson.string(objectValue, "meetingID"),
                    ChatMeetingJson.string(objectValue, "roomID"),
                    ChatMeetingJson.string(objectValue, "conversationID"),
                    ChatMeetingJson.string(objectValue, "creatorID"),
                    ChatMeetingJson.string(objectValue, "creatorName"),
                    ChatMeetingJson.string(objectValue, "title"),
                    ChatMeetingJson.number(objectValue, "createdAt"),
                    objectValue.getAsJsonArray("attendeeIDs")?.map { entry ->
                        require(entry.isJsonPrimitive && entry.asJsonPrimitive.isString)
                        entry.asString.also { require(it.isNotEmpty() && ChatMeetingJson.bounded(it, 256)) }
                    }?.distinct(),
                ).takeIf { it.valid && (it.attendeeIDs == null || it.businessID == ENDED_ID) }
            }.getOrNull()
        }
    }
}

internal fun meetingDirectPeerID(conversationID: String): String? =
    ConversationIDUtil.userIdOrNull(conversationID)?.takeIf { it.isNotBlank() && ChatMeetingJson.bounded(it, 256) }

internal fun quickMeetingDirectPeerID(conversationID: String, localUserID: String): String? =
    meetingDirectPeerID(conversationID)?.takeIf { localUserID.isNotBlank() && it != localUserID }

internal object ChatMeetingDirectCall {
    private const val BUSINESS_ID = "demo.meeting.direct.call"
    private const val MAX_JSON_BYTES = 256
    private val roomIDPattern = Regex("chat_[0-9a-f]{32}")

    internal fun encode(roomID: String): String? {
        if (!isRoomID(roomID)) return null
        return JsonObject().apply {
            addProperty("businessID", BUSINESS_ID)
            addProperty("roomID", roomID)
        }.toString()
    }

    internal fun matches(payload: String, sdkRoomID: String): Boolean {
        if (!isRoomID(sdkRoomID) || !ChatMeetingJson.bounded(payload, MAX_JSON_BYTES)) return false
        return runCatching {
            JsonReader(StringReader(payload)).use { reader ->
                val fields = mutableMapOf<String, String>()
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    if (name !in setOf("businessID", "roomID") || name in fields || reader.peek() != JsonToken.STRING) {
                        return false
                    }
                    fields[name] = reader.nextString()
                }
                reader.endObject()
                reader.peek() == JsonToken.END_DOCUMENT && fields["businessID"] == BUSINESS_ID && fields["roomID"] == sdkRoomID
            }
        }.getOrDefault(false)
    }

    internal fun isRoomID(roomID: String): Boolean = roomIDPattern.matches(roomID)

    internal fun isForAccount(callerID: String, calleeID: String, loginUserID: String, imUserID: String): Boolean =
        callerID.isNotBlank() && ChatMeetingJson.bounded(callerID, 256) && calleeID.isNotBlank() &&
            ChatMeetingJson.bounded(calleeID, 256) && callerID != calleeID && calleeID == imUserID &&
            (loginUserID.isEmpty() || calleeID == loginUserID)

    internal fun localMeeting(roomID: String, title: String, ownerName: String, participantCount: Int, fallbackTitle: String): ChatMeetingMessage =
        ChatMeetingPushInvitation(roomID, title.take(512), ownerName.take(256), participantCount).localMeeting(fallbackTitle)

    internal fun resolveLocalMeeting(roomOnly: ChatMeetingMessage, known: ChatMeetingMessage?): ChatMeetingMessage =
        known?.takeIf {
            it.valid && it.roomID == roomOnly.roomID && it.directPeerID != null && it.businessID == ChatMeetingMessage.INVITATION_ID
        } ?: roomOnly

    internal fun quickInvitation(message: ChatMeetingMessage, callerID: String, calleeID: String, ownerID: String): ChatMeetingMessage? {
        if (ownerID.isNotEmpty() && ownerID != callerID) return null
        return message.localDirectInvitation(callerID, calleeID, calleeID)
    }
}

internal data class ChatMeetingPushInvitation(val roomID: String, val title: String, val ownerName: String, val memberCount: Int) {
    internal fun localMeeting(fallbackTitle: String): ChatMeetingMessage = ChatMeetingMessage(
        businessID = ChatMeetingMessage.INVITATION_ID,
        version = 1,
        meetingID = roomID.removePrefix("chat_").let { id ->
            listOf(id.take(8), id.substring(8, 12), id.substring(12, 16), id.substring(16, 20), id.substring(20)).joinToString("-")
        },
        roomID = roomID,
        conversationID = "",
        creatorID = "",
        creatorName = ownerName,
        title = title.ifBlank { fallbackTitle },
        createdAt = System.currentTimeMillis() / 1000.0,
    )

    companion object {
        private val demoRoomID = Regex("chat_[0-9a-f]{32}")

        fun decode(ext: String): ChatMeetingPushInvitation? = runCatching {
            val payload = ChatMeetingJson.parse(ext, 4096) ?: return null
            if (ChatMeetingJson.string(payload, "NotificationType") != "conference_invitation") return null
            val roomID = ChatMeetingJson.string(payload, "RoomId")
            if (!demoRoomID.matches(roomID)) return null
            val title = payload.get("RoomName")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
            val owner = payload.get("OwnerName")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
            val count = runCatching { ChatMeetingJson.integer(payload, "MemberCount") }.getOrDefault(0)
            ChatMeetingPushInvitation(roomID, title.take(512), owner.take(256), count.coerceAtLeast(0))
        }.getOrNull()
    }
}

public data class ChatMeetingPerson(
    @field:SerializedName("id") val id: String,
    @field:SerializedName("name") val name: String,
    @Transient val avatar: String = ""
) {
    public fun displayName(fallback: String = ""): String =
        listOf(name, fallback, id).map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "?"

    public companion object {
        public fun ordered(
            incoming: List<ChatMeetingPerson>,
            previous: List<ChatMeetingPerson>
        ): List<ChatMeetingPerson> {
            val latest = linkedMapOf<String, ChatMeetingPerson>()
            incoming.filter { it.id.isNotEmpty() }.forEach { latest[it.id] = it }
            return (previous.map { it.id } + latest.keys).distinct().mapNotNull { latest[it] }
        }
    }
}

public enum class ChatMeetingStatus { STARTING, CHECKING, RUNNING, ENDED, UNAVAILABLE }

public data class ChatMeetingSnapshot(
    val status: ChatMeetingStatus = ChatMeetingStatus.CHECKING,
    val participants: List<ChatMeetingPerson> = emptyList(),
    val participantCount: Int? = null,
    val joined: Boolean = false,
    val busy: Boolean = false
)

public data class ChatMeetingGroupState(
    @field:SerializedName("version") val version: Int,
    @field:SerializedName("meetingID") val meetingID: String,
    @field:SerializedName("roomID") val roomID: String,
    @field:SerializedName("participantCount") val participantCount: Int,
    @field:SerializedName("participants") val participants: List<ChatMeetingPerson>,
    @field:SerializedName("ended") val ended: Boolean,
    @field:SerializedName("updatedAt") val updatedAt: Double,
    @field:SerializedName("additionalParticipantIDs") val additionalParticipantIDs: List<String>? = null,
) {
    public val valid: Boolean
        get() = version == 1 && ChatMeetingJson.validRoom(meetingID, roomID)
            && participantCount in 0..100_000 && (ended || participantCount > 0)
            && participants.size <= LEGACY_PREVIEW_SIZE && updatedAt.isFinite() && updatedAt >= 0
            && participants.all { it.id.isNotEmpty() && ChatMeetingJson.bounded(it.id, 256)
                && ChatMeetingJson.bounded(it.name, 128) }

    public val isValid: Boolean get() = valid

    internal val rosterParticipants: List<ChatMeetingPerson>
        get() {
            val ids = additionalParticipantIDs?.takeIf { !ended && it.size <= minOf(MAX_ROSTER_SIZE, participantCount) - participants.size }
                ?: return participants
            val seen = participants.mapTo(mutableSetOf()) { it.id }
            if (ids.any { it.isEmpty() || !ChatMeetingJson.bounded(it, 256) || !seen.add(it) }) return participants
            return participants + ids.map { ChatMeetingPerson(it, "") }
        }

    public companion object {
        public const val ATTRIBUTE_KEY: String = "demo_meeting_states"
        public const val attributeKey: String = ATTRIBUTE_KEY
        internal const val LEGACY_PREVIEW_SIZE = 4
        internal const val MAX_ROSTER_SIZE = 100
        internal const val WRITE_BYTE_LIMIT = 3 * 1024
        internal const val MINIMUM_WRITE_BYTE_LIMIT = 512
        private const val MAX_JSON_BYTES = 4096

        public fun decodeStates(json: String?): Map<String, ChatMeetingGroupState> {
            val objectValue = ChatMeetingJson.parse(json, MAX_JSON_BYTES) ?: return emptyMap()
            return runCatching {
                objectValue.entrySet().map { (key, element) -> key to decodeState(element.asJsonObject) }
                    .filter { (key, state) -> key == state.meetingID && state.valid }.toMap()
            }.getOrDefault(emptyMap())
        }

        public fun encodeStates(
            states: Map<String, ChatMeetingGroupState>,
            keeping: String,
            byteLimit: Int = WRITE_BYTE_LIMIT
        ): String? {
            val retained = states.filter { (key, state) -> key == state.meetingID && state.valid }.toMutableMap()
            if (keeping !in retained) return null
            while (true) {
                val json = ChatMeetingJson.gson.toJson(retained)
                if (ChatMeetingJson.bounded(json, byteLimit)) return json
                val oldest = retained.values.filter { it.meetingID != keeping }
                    .minWithOrNull(compareBy<ChatMeetingGroupState> { !it.ended }
                        .thenBy { it.updatedAt }.thenBy { it.meetingID })
                if (oldest != null) {
                    retained.remove(oldest.meetingID)
                } else {
                    val state = retained[keeping] ?: return null
                    val ids = state.additionalParticipantIDs.orEmpty()
                    retained[keeping] = when {
                        ids.isNotEmpty() -> state.copy(additionalParticipantIDs = ids.dropLast(1).takeIf { it.isNotEmpty() })
                        state.participants.isNotEmpty() -> state.copy(participants = emptyList())
                        else -> return null
                    }
                }
            }
        }

        private fun decodeState(value: JsonObject): ChatMeetingGroupState {
            val array = value.get("participants")
            require(array != null && array.isJsonArray)
            val people = array.asJsonArray.map { element ->
                val person = element.asJsonObject
                ChatMeetingPerson(ChatMeetingJson.string(person, "id"),
                    ChatMeetingJson.string(person, "name"))
            }
            val ended = value.get("ended")
            require(ended != null && ended.isJsonPrimitive && ended.asJsonPrimitive.isBoolean)
            val additionalIDs = value.get("additionalParticipantIDs")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.takeIf { it.size() <= MAX_ROSTER_SIZE - people.size }
                ?.takeIf { ids -> ids.all { it.isJsonPrimitive && it.asJsonPrimitive.isString } }
                ?.map { it.asString }
            return ChatMeetingGroupState(
                ChatMeetingJson.integer(value, "version"), ChatMeetingJson.string(value, "meetingID"),
                ChatMeetingJson.string(value, "roomID"), ChatMeetingJson.integer(value, "participantCount"),
                people, ended.asBoolean, ChatMeetingJson.number(value, "updatedAt"), additionalIDs,
            )
        }
    }
}

private object ChatMeetingJson {
    val gson: Gson = Gson()
    private val canonicalUUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    fun bounded(value: String, limit: Int): Boolean = value.toByteArray(Charsets.UTF_8).size <= limit

    fun validRoom(meetingID: String, roomID: String): Boolean = canonicalUUID.matches(meetingID)
        && roomID == "chat_" + meetingID.lowercase().replace("-", "")

    fun parse(json: String?, limit: Int): JsonObject? {
        if (json == null || !bounded(json, limit) || !safeDepth(json)) return null
        return runCatching { JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject }.getOrNull()
    }

    fun string(value: JsonObject, field: String): String {
        val element = primitive(value, field)
        require(element.asJsonPrimitive.isString)
        return element.asString
    }

    fun number(value: JsonObject, field: String): Double {
        val element = primitive(value, field)
        require(element.asJsonPrimitive.isNumber)
        return element.asDouble.also { require(it.isFinite()) }
    }

    fun integer(value: JsonObject, field: String): Int {
        val element = primitive(value, field)
        require(element.asJsonPrimitive.isNumber)
        return element.asBigDecimal.intValueExact()
    }

    private fun primitive(value: JsonObject, field: String): JsonElement {
        val element = value.get(field)
        require(element != null && element.isJsonPrimitive)
        return element
    }

    private fun safeDepth(json: String): Boolean {
        var depth = 0
        var quoted = false
        var escaped = false
        for (character in json) {
            if (quoted) {
                if (escaped) escaped = false
                else if (character == '\\') escaped = true
                else if (character == '"') quoted = false
            } else {
                when (character) {
                    '"' -> quoted = true
                    '{', '[' -> if (++depth > 12) return false
                    '}', ']' -> if (--depth < 0) return false
                }
            }
        }
        return depth == 0 && !quoted
    }
}
