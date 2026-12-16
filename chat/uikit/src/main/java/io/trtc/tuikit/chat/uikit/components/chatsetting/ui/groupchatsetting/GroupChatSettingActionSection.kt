package io.trtc.tuikit.chat.uikit.components.chatsetting.ui.groupchatsetting

import android.content.Context
import io.trtc.tuikit.chat.uikit.R
import io.trtc.tuikit.chat.uikit.components.chatsetting.model.ChatSettingCustomItem
import io.trtc.tuikit.chat.uikit.components.chatsetting.model.ChatSettingItemIDs
import io.trtc.tuikit.chat.uikit.components.chatsetting.model.ChatSettingSectionIDs
import io.trtc.tuikit.chat.uikit.components.chatsetting.model.GroupChatSettingItemContext
import io.trtc.tuikit.chat.uikit.components.chatsetting.ui.GroupMemberPickerDialog
import io.trtc.tuikit.chat.uikit.components.chatsetting.ui.SettingRowButton
import io.trtc.tuikit.chat.uikit.components.chatsetting.viewmodel.GroupChatSettingViewModel
import io.trtc.tuikit.chat.uikit.components.widgets.ChatAlertDialog
import io.trtc.tuikit.chat.uikit.components.widgets.cancelButton
import io.trtc.tuikit.chat.uikit.components.widgets.confirmButton
import io.trtc.tuikit.chat.uikit.components.widgets.ChatToast
import io.trtc.tuikit.atomicxcore.api.group.GroupMemberRole
import io.trtc.tuikit.chat.uikit.components.widgets.ActionItem
import io.trtc.tuikit.chat.uikit.components.widgets.ActionSheet

internal class GroupChatSettingActionSection(
    private val context: Context,
    private val onGroupDeletedProvider: () -> (() -> Unit)?,
) {
    fun buildItems(viewModel: GroupChatSettingViewModel): List<ChatSettingCustomItem<GroupChatSettingItemContext>> {
        return listOf(
            ChatSettingCustomItem(
                ChatSettingItemIDs.GROUP_TRANSFER_OWNER,
                ChatSettingSectionIDs.GROUP_ACTIONS,
            ) { createTransferOwnerRow(viewModel) },
            ChatSettingCustomItem(
                ChatSettingItemIDs.GROUP_CLEAR_HISTORY,
                ChatSettingSectionIDs.GROUP_ACTIONS,
            ) { createClearHistoryRow(viewModel) },
            ChatSettingCustomItem(
                ChatSettingItemIDs.GROUP_DELETE_AND_QUIT,
                ChatSettingSectionIDs.GROUP_ACTIONS,
            ) { createDeleteAndQuitRow(viewModel) },
            ChatSettingCustomItem(
                ChatSettingItemIDs.GROUP_DISMISS,
                ChatSettingSectionIDs.GROUP_ACTIONS,
            ) { createDismissGroupRow(viewModel) },
        )
    }

    private fun createTransferOwnerRow(viewModel: GroupChatSettingViewModel): SettingRowButton {
        return SettingRowButton(context).apply {
            setTitle(context.getString(R.string.chat_setting_transfer_group_owner))
            setButtonStyle(SettingRowButton.Style.LINK)
            setOnClickListener {
                viewModel.loadAllGroupMembers {
                    val candidates = viewModel.memberList.value
                        .filter { it.role != GroupMemberRole.OWNER }
                    GroupMemberPickerDialog(
                        context = context,
                        title = context.getString(R.string.chat_setting_transfer_group_owner),
                        candidates = candidates,
                        maxSelection = 1,
                        onConfirm = { selected ->
                            val member = selected.firstOrNull() ?: return@GroupMemberPickerDialog
                            ChatAlertDialog(context).apply {
                                init {
                                    content = context.getString(R.string.chat_setting_tansfer_owner_tips)
                                    confirmButton(
                                        context.getString(R.string.uikit_confirm),
                                        type = ChatAlertDialog.TextColorPreset.RED
                                    ) { _ ->
                                        viewModel.changeOwner(member.userID)
                                    }
                                    cancelButton(context.getString(R.string.uikit_cancel))
                                }
                                show()
                            }
                        }
                    ).show()
                }
            }
        }
    }

    private fun createClearHistoryRow(viewModel: GroupChatSettingViewModel): SettingRowButton {
        return SettingRowButton(context).apply {
            setTitle(context.getString(R.string.chat_setting_clear_history_messages))
            setDangerStyle(true)
            setOnClickListener {
                ChatAlertDialog(context).apply {
                    init {
                        content = context.getString(R.string.chat_setting_clear_group_history_messages_tips)
                        confirmButton(
                            context.getString(R.string.chat_setting_clear),
                            type = ChatAlertDialog.TextColorPreset.RED,
                            isBold = true
                        ) { _ ->
                            viewModel.clearChatHistory()
                        }
                        cancelButton(context.getString(R.string.uikit_cancel))
                    }
                    show()
                }
            }
        }
    }

    // 04-03: leaving the group confirms through the WeChat bottom sheet.
    private fun createDeleteAndQuitRow(viewModel: GroupChatSettingViewModel): SettingRowButton {
        return SettingRowButton(context).apply {
            setTitle(context.getString(R.string.chat_setting_delete_and_quit))
            setDangerStyle(true)
            setOnClickListener {
                ActionSheet.show(
                    context = context,
                    options = listOf(
                        ActionItem(text = context.getString(R.string.chat_setting_delete_and_quit), isDestructive = true)
                    ),
                    title = context.getString(R.string.chat_setting_quit_group_sheet_desc)
                ) {
                    viewModel.quitGroup(
                        onSuccess = { onGroupDeletedProvider()?.invoke() },
                        onFailure = { _, desc ->
                            ChatToast.show(context, desc, style = ChatToast.Style.ERROR)
                        }
                    )
                }
            }
        }
    }

    private fun createDismissGroupRow(viewModel: GroupChatSettingViewModel): SettingRowButton {
        return SettingRowButton(context).apply {
            setTitle(context.getString(R.string.chat_setting_dismiss_group))
            setDangerStyle(true)
            // 04-03: dismissing the group confirms through the same WeChat bottom sheet as leaving.
            setOnClickListener {
                ActionSheet.show(
                    context = context,
                    options = listOf(
                        ActionItem(text = context.getString(R.string.chat_setting_dismiss_group), isDestructive = true)
                    ),
                    title = context.getString(R.string.chat_setting_dismiss_group_tips)
                ) {
                    viewModel.dismissGroup(
                        onSuccess = { onGroupDeletedProvider()?.invoke() },
                        onFailure = { _, desc ->
                            ChatToast.show(context, desc, style = ChatToast.Style.ERROR)
                        }
                    )
                }
            }
        }
    }
}
