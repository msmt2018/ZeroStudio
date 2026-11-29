/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.zerostudio.idea.utils

// import com.zerostudio.idea.actions.lsp.*
import android.content.Context
import com.zerostudio.idea.actions.ActionItem.Location.EDITOR_FILE_TABS
import com.zerostudio.idea.actions.ActionItem.Location.EDITOR_FILE_TREE
import com.zerostudio.idea.actions.ActionItem.Location.EDITOR_TOOLBAR
import com.zerostudio.idea.actions.ActionsRegistry
import com.zerostudio.idea.actions.build.ProjectSyncAction
import com.zerostudio.idea.actions.build.QuickRunWithCancellationAction
import com.zerostudio.idea.actions.build.RunTasksAction
import com.zerostudio.idea.actions.code.CodeActionsMenu
import com.zerostudio.idea.actions.cursor.*
import com.zerostudio.idea.actions.editor.CopyAction
import com.zerostudio.idea.actions.editor.ColorQueryTextAction
import com.zerostudio.idea.actions.editor.ColorQueryToolbarAction
import com.zerostudio.idea.actions.editor.CutAction
import com.zerostudio.idea.actions.editor.ExpandSelectionAction
import com.zerostudio.idea.actions.editor.LongSelectAction
import com.zerostudio.idea.actions.editor.PasteAction
import com.zerostudio.idea.actions.editor.SelectAllAction
import com.zerostudio.idea.actions.editor.SystemTextMenuAction
import com.zerostudio.idea.actions.etc.DisconnectLogSendersAction
import com.zerostudio.idea.actions.etc.FindActionMenu
import com.zerostudio.idea.actions.etc.LaunchAppAction
import com.zerostudio.idea.actions.etc.OpenDeviceConnectionAction
import com.zerostudio.idea.actions.etc.PreviewComposeAction
import com.zerostudio.idea.actions.etc.PreviewLayoutAction
import com.zerostudio.idea.actions.etc.ReloadColorSchemesAction
import com.zerostudio.idea.actions.etc.markdown.MarkdownPreviewAction
import com.zerostudio.idea.actions.etc.image.ImagePreviewAction
import com.zerostudio.idea.actions.etc.universal.UniversalPreviewAction
import com.zerostudio.idea.actions.etc.audio.AudioPreviewAction
import com.zerostudio.idea.actions.etc.video.VideoPreviewAction
import com.zerostudio.idea.actions.etc.web.WebPreviewAction
import com.zerostudio.idea.actions.file.CloseAllFilesAction
import com.zerostudio.idea.actions.file.CloseFileAction
import com.zerostudio.idea.actions.file.CloseOtherFilesAction
import com.zerostudio.idea.actions.file.FormatCodeAction
import com.zerostudio.idea.actions.file.SaveFileAction
import com.zerostudio.idea.actions.filetree.ConvertPathToAction
import com.zerostudio.idea.actions.filetree.CopyPathAction
import com.zerostudio.idea.actions.filetree.DeleteAction
import com.zerostudio.idea.actions.filetree.GitAddAction
import com.zerostudio.idea.actions.filetree.GitBranchSwitchAction
import com.zerostudio.idea.actions.filetree.GitBranchesListAction
import com.zerostudio.idea.actions.filetree.GitCommitAction
import com.zerostudio.idea.actions.filetree.GitFetchAction
import com.zerostudio.idea.actions.filetree.GitForcePushAction
import com.zerostudio.idea.actions.filetree.GitLogAction
import com.zerostudio.idea.actions.filetree.GitOpenFullUiAction
import com.zerostudio.idea.actions.filetree.GitPullAction
import com.zerostudio.idea.actions.filetree.GitPushAction
import com.zerostudio.idea.actions.filetree.GitRevertAction
import com.zerostudio.idea.actions.filetree.GitRevertForceAction
import com.zerostudio.idea.actions.filetree.GitStatusAction
import com.zerostudio.idea.actions.filetree.GitUnstageAction
import com.zerostudio.idea.actions.filetree.NewFileAction
import com.zerostudio.idea.actions.filetree.NewFileOrFolderAction
import com.zerostudio.idea.actions.filetree.NewFolderAction
import com.zerostudio.idea.actions.filetree.OpenWithAction
import com.zerostudio.idea.actions.filetree.RefactorRenameAction
import com.zerostudio.idea.actions.filetree.RenameAction
import com.zerostudio.idea.actions.menu.EditorEditLineMenuAction
import com.zerostudio.idea.actions.text.RedoAction
import com.zerostudio.idea.actions.text.UndoAction

/**
 * Takes care of registering actions to the actions registry for the editor activity.
 *
 * @author Akash Yadav
 */
class EditorActivityActions {

  companion object {

    @JvmStatic
    fun register(context: Context) {
      clear()
      val registry = ActionsRegistry.getInstance()
      var order = 0

      // Toolbar actions
      registry.registerAction(UndoAction(context, order++))
      registry.registerAction(RedoAction(context, order++))
      registry.registerAction(QuickRunWithCancellationAction(context, order++))
      registry.registerAction(RunTasksAction(context, order++))
      registry.registerAction(SaveFileAction(context, order++))
      registry.registerAction(EditorEditLineMenuAction(context, order++))
      registry.registerAction(CodeActionsMenu(context, order++))
      registry.registerAction(CursorActionsMenu(context, order++))
      registry.registerAction(PreviewLayoutAction(context, order++))
      registry.registerAction(PreviewComposeAction(context, order++))
      registry.registerAction(MarkdownPreviewAction(context, order++))
      registry.registerAction(ImagePreviewAction(context, order++))
      registry.registerAction(UniversalPreviewAction(context, order++))
      registry.registerAction(AudioPreviewAction(context, order++))
      registry.registerAction(VideoPreviewAction(context, order++))
      registry.registerAction(WebPreviewAction(context, order++))
      registry.registerAction(FindActionMenu(context, order++))
      registry.registerAction(ProjectSyncAction(context, order++))
      registry.registerAction(ReloadColorSchemesAction(context, order++))
      registry.registerAction(DisconnectLogSendersAction(context, order++))
      registry.registerAction(LaunchAppAction(context, order++))
      registry.registerAction(OpenDeviceConnectionAction(context, order++))
      registry.registerAction(ColorQueryToolbarAction(context, order++))

      // editor text actions
      registry.registerAction(SelectAllAction(context, order++))
      registry.registerAction(CutAction(context, order++))
      registry.registerAction(CopyAction(context, order++))
      registry.registerAction(PasteAction(context, order++))
      registry.registerAction(ColorQueryTextAction(context, order++))
      registry.registerAction(LongSelectAction(context, order++))
      registry.registerAction(ExpandSelectionAction(context, order++))
      registry.registerAction(FormatCodeAction(context, order++))
      registry.registerAction(SystemTextMenuAction(context, order++))
      registry.registerAction(EditorEditLineMenuAction(context, order++))

      // file tab actions
      registry.registerAction(CloseFileAction(context, order++))
      registry.registerAction(CloseOtherFilesAction(context, order++))
      registry.registerAction(CloseAllFilesAction(context, order++))

      // file tree actions
      registry.registerAction(CopyPathAction(context, order++))
      registry.registerAction(DeleteAction(context, order++))
      registry.registerAction(NewFileAction(context, order++))
      registry.registerAction(NewFolderAction(context, order++))
      registry.registerAction(OpenWithAction(context, order++))
      registry.registerAction(NewFileOrFolderAction(context, order++))
      registry.registerAction(RenameAction(context, order++))
      registry.registerAction(RefactorRenameAction(context, order++))
      registry.registerAction(ConvertPathToAction(context, order++))

      // git 文件级 actions (BaseFileTreeGitAction 会自动检查当前项目是否在 git 仓库中,
      // 不在 git 仓库中则全部隐藏, 所以可以无脑注册)
      registry.registerAction(GitAddAction(context, order++))
      registry.registerAction(GitUnstageAction(context, order++))
      registry.registerAction(GitRevertAction(context, order++))
      registry.registerAction(GitRevertForceAction(context, order++))
      registry.registerAction(GitOpenFullUiAction(context, order++))

      // git 仓库级 actions
      registry.registerAction(GitStatusAction(context, order++))
      registry.registerAction(GitCommitAction(context, order++))
      registry.registerAction(GitPullAction(context, order++))
      registry.registerAction(GitPushAction(context, order++))
      registry.registerAction(GitForcePushAction(context, order++))
      registry.registerAction(GitFetchAction(context, order++))
      registry.registerAction(GitBranchSwitchAction(context, order++))
      registry.registerAction(GitBranchesListAction(context, order++))
      registry.registerAction(GitLogAction(context, order++))
    }

    @JvmStatic
    fun clear() {
      // EDITOR_TEXT_ACTIONS should not be cleared as the language servers register actions there as
      // well
      val locations = arrayOf(EDITOR_TOOLBAR, EDITOR_FILE_TABS, EDITOR_FILE_TREE)
      val registry = ActionsRegistry.getInstance()
      locations.forEach(registry::clearActions)
    }
  }
}
