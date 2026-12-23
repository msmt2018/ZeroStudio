package com.zerostudio.idea.terminal.resources

import android.app.Application
import com.zerostudio.idea.terminal.R

/**
 * Compatibility resource accessors for terminal UI code migrated from the former
 * generated Termux resource package. Resource ownership remains in terminal:app.
 */
object strings {
    @JvmField val all_file_access: Int = R.string.all_file_access
    @JvmField val all_file_access_desc: Int = R.string.all_file_access_desc
    @JvmField val alpine_desc: Int = R.string.alpine_desc
    @JvmField val alpine_root: Int = R.string.alpine_root
    @JvmField val alpine_root_desc: Int = R.string.alpine_root_desc
    @JvmField val android_desc: Int = R.string.android_desc
    @JvmField val appearance_and_interface: Int = R.string.appearance_and_interface
    @JvmField val apply: Int = R.string.apply
    @JvmField val arch_desc: Int = R.string.arch_desc
    @JvmField val arch_installing_rootfs: Int = R.string.arch_installing_rootfs
    @JvmField val arch_root: Int = R.string.arch_root
    @JvmField val arch_root_desc: Int = R.string.arch_root_desc
    @JvmField val attention: Int = R.string.attention
    @JvmField val bell: Int = R.string.bell
    @JvmField val bell_desc: Int = R.string.bell_desc
    @JvmField val cancel: Int = R.string.cancel
    @JvmField val close_last_session: Int = R.string.close_last_session
    @JvmField val close_last_session_desc: Int = R.string.close_last_session_desc
    @JvmField val close_last_session_exit: Int = R.string.close_last_session_exit
    @JvmField val close_last_session_exit_desc: Int = R.string.close_last_session_exit_desc
    @JvmField val close_last_session_new: Int = R.string.close_last_session_new
    @JvmField val close_last_session_new_desc: Int = R.string.close_last_session_new_desc
    @JvmField val color_scheme: Int = R.string.color_scheme
    @JvmField val color_scheme_desc: Int = R.string.color_scheme_desc
    @JvmField val current_file_title: Int = R.string.current_file_title
    @JvmField val custom_background: Int = R.string.custom_background
    @JvmField val custom_font: Int = R.string.custom_font
    @JvmField val customizations: Int = R.string.customizations
    @JvmField val debian_desc: Int = R.string.debian_desc
    @JvmField val debian_root_desc: Int = R.string.debian_root_desc
    @JvmField val default_shell: Int = R.string.default_shell
    @JvmField val default_working_mode: Int = R.string.default_working_mode
    @JvmField val diagnostic_log_description: Int = R.string.diagnostic_log_description
    @JvmField val diagnostic_log_preparing: Int = R.string.diagnostic_log_preparing
    @JvmField val diagnostic_log_read_failed: Int = R.string.diagnostic_log_read_failed
    @JvmField val diagnostic_log_share: Int = R.string.diagnostic_log_share
    @JvmField val diagnostic_log_share_failed: Int = R.string.diagnostic_log_share_failed
    @JvmField val diagnostic_log_title: Int = R.string.diagnostic_log_title
    @JvmField val download_panel_title: Int = R.string.download_panel_title
    @JvmField val downloading: Int = R.string.downloading
    @JvmField val font_hint: Int = R.string.font_hint
    @JvmField val hide_soft_keyboard: Int = R.string.hide_soft_keyboard
    @JvmField val hide_soft_keyboard_desc: Int = R.string.hide_soft_keyboard_desc
    @JvmField val horizontal_statusbar: Int = R.string.horizontal_statusbar
    @JvmField val horizontal_statusbar_desc: Int = R.string.horizontal_statusbar_desc
    @JvmField val horizontal_titlebar: Int = R.string.horizontal_titlebar
    @JvmField val horizontal_titlebar_desc: Int = R.string.horizontal_titlebar_desc
    @JvmField val input_and_feedback: Int = R.string.input_and_feedback
    @JvmField val input_mode: Int = R.string.input_mode
    @JvmField val input_mode_default: Int = R.string.input_mode_default
    @JvmField val input_mode_default_desc: Int = R.string.input_mode_default_desc
    @JvmField val input_mode_desc: Int = R.string.input_mode_desc
    @JvmField val input_mode_type_null: Int = R.string.input_mode_type_null
    @JvmField val input_mode_type_null_desc: Int = R.string.input_mode_type_null_desc
    @JvmField val input_mode_visible_password: Int = R.string.input_mode_visible_password
    @JvmField val input_mode_visible_password_desc: Int = R.string.input_mode_visible_password_desc
    @JvmField val install_logs_title: Int = R.string.install_logs_title
    @JvmField val install_logs_waiting: Int = R.string.install_logs_waiting
    @JvmField val installing: Int = R.string.installing
    @JvmField val keyboard_shortcuts: Int = R.string.keyboard_shortcuts
    @JvmField val keyboard_shortcuts_desc: Int = R.string.keyboard_shortcuts_desc
    @JvmField val layout_mode: Int = R.string.layout_mode
    @JvmField val layout_mode_classic: Int = R.string.layout_mode_classic
    @JvmField val layout_mode_classic_desc: Int = R.string.layout_mode_classic_desc
    @JvmField val layout_mode_desc: Int = R.string.layout_mode_desc
    @JvmField val layout_mode_tab_bar: Int = R.string.layout_mode_tab_bar
    @JvmField val layout_mode_tab_bar_desc: Int = R.string.layout_mode_tab_bar_desc
    @JvmField val network_error: Int = R.string.network_error
    @JvmField val no_font_selected: Int = R.string.no_font_selected
    @JvmField val no_image_selected: Int = R.string.no_image_selected
    @JvmField val overall_progress_title: Int = R.string.overall_progress_title
    @JvmField val permissions: Int = R.string.permissions
    @JvmField val retry_setup: Int = R.string.retry_setup
    @JvmField val rootfs_progress_title: Int = R.string.rootfs_progress_title
    @JvmField val scrollback_lines: Int = R.string.scrollback_lines
    @JvmField val session: Int = R.string.session
    @JvmField val session_behavior: Int = R.string.session_behavior
    @JvmField val settings: Int = R.string.settings
    @JvmField val settings_appearance_and_layout: Int = R.string.settings_appearance_and_layout
    @JvmField val settings_appearance_summary: Int = R.string.settings_appearance_summary
    @JvmField val settings_back: Int = R.string.settings_back
    @JvmField val settings_done: Int = R.string.settings_done
    @JvmField val settings_help_and_diagnostics: Int = R.string.settings_help_and_diagnostics
    @JvmField val settings_keyboard_and_input: Int = R.string.settings_keyboard_and_input
    @JvmField val settings_keyboard_summary: Int = R.string.settings_keyboard_summary
    @JvmField val settings_permissions_summary: Int = R.string.settings_permissions_summary
    @JvmField val settings_root_environment: Int = R.string.settings_root_environment
    @JvmField val settings_sessions: Int = R.string.settings_sessions
    @JvmField val settings_startup: Int = R.string.settings_startup
    @JvmField val settings_terminal_and_sessions: Int = R.string.settings_terminal_and_sessions
    @JvmField val settings_terminal_summary: Int = R.string.settings_terminal_summary
    @JvmField val setup_failed: Int = R.string.setup_failed
    @JvmField val shell_ash_desc: Int = R.string.shell_ash_desc
    @JvmField val shell_bash_desc: Int = R.string.shell_bash_desc
    @JvmField val shell_zsh_desc: Int = R.string.shell_zsh_desc
    @JvmField val shortcut_capture_hint: Int = R.string.shortcut_capture_hint
    @JvmField val shortcut_capture_title: Int = R.string.shortcut_capture_title
    @JvmField val shortcut_clear: Int = R.string.shortcut_clear
    @JvmField val shortcut_close_session: Int = R.string.shortcut_close_session
    @JvmField val shortcut_close_session_desc: Int = R.string.shortcut_close_session_desc
    @JvmField val shortcut_new_session: Int = R.string.shortcut_new_session
    @JvmField val shortcut_new_session_desc: Int = R.string.shortcut_new_session_desc
    @JvmField val shortcut_paste: Int = R.string.shortcut_paste
    @JvmField val shortcut_paste_desc: Int = R.string.shortcut_paste_desc
    @JvmField val shortcut_switch_by_number: Int = R.string.shortcut_switch_by_number
    @JvmField val shortcut_switch_by_number_desc: Int = R.string.shortcut_switch_by_number_desc
    @JvmField val shortcut_switch_next: Int = R.string.shortcut_switch_next
    @JvmField val shortcut_switch_next_desc: Int = R.string.shortcut_switch_next_desc
    @JvmField val shortcut_switch_prev: Int = R.string.shortcut_switch_prev
    @JvmField val shortcut_switch_prev_desc: Int = R.string.shortcut_switch_prev_desc
    @JvmField val statusbar: Int = R.string.statusbar
    @JvmField val statusbar_desc: Int = R.string.statusbar_desc
    @JvmField val terminal_env_alpine: Int = R.string.terminal_env_alpine
    @JvmField val terminal_env_android: Int = R.string.terminal_env_android
    @JvmField val terminal_env_android_root_unavailable_desc: Int = R.string.terminal_env_android_root_unavailable_desc
    @JvmField val terminal_env_android_root_unavailable_title: Int = R.string.terminal_env_android_root_unavailable_title
    @JvmField val terminal_env_arch: Int = R.string.terminal_env_arch
    @JvmField val terminal_env_debian: Int = R.string.terminal_env_debian
    @JvmField val terminal_env_root_toggle: Int = R.string.terminal_env_root_toggle
    @JvmField val terminal_env_root_toggle_desc: Int = R.string.terminal_env_root_toggle_desc
    @JvmField val terminal_env_ubuntu: Int = R.string.terminal_env_ubuntu
    @JvmField val terminal_environment: Int = R.string.terminal_environment
    @JvmField val text_size: Int = R.string.text_size
    @JvmField val titlebar: Int = R.string.titlebar
    @JvmField val titlebar_desc: Int = R.string.titlebar_desc
    @JvmField val toolbar_warning: Int = R.string.toolbar_warning
    @JvmField val transfer_rate_title: Int = R.string.transfer_rate_title
    @JvmField val ubuntu_desc: Int = R.string.ubuntu_desc
    @JvmField val ubuntu_root_desc: Int = R.string.ubuntu_root_desc
    @JvmField val use_shizuku: Int = R.string.use_shizuku
    @JvmField val use_shizuku_desc: Int = R.string.use_shizuku_desc
    @JvmField val vibrate: Int = R.string.vibrate
    @JvmField val vibrate_desc: Int = R.string.vibrate_desc
    @JvmField val virtual_keys: Int = R.string.virtual_keys
    @JvmField val virtual_keys_desc: Int = R.string.virtual_keys_desc
    @JvmField val wallpaper_alpha: Int = R.string.wallpaper_alpha
}

object drawables {
    @JvmField val terminal: Int = R.drawable.terminal
}

/** Process application reference retained for legacy resource helper call sites. */
object Res {
    @JvmField
    var application: Application? = null
}

fun Int.getString(): String {
    val app = requireNotNull(Res.application ?: com.zerostudio.idea.terminal.libcommons.application) {
        "Terminal application has not been attached"
    }
    return app.getString(this)
}
