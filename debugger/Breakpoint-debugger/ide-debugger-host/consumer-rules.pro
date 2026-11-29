# Add project specific ProGuard rules here.
# -keep class com.zerostudio.idea.zerostudio.ide.debugger.host.** { *; }
# host ADRT 的类需要在混淆后仍能被动态加载 / 反射调用
-keep class com.zerostudio.idea.zerostudio.ide.debugger.host.HostAttachAgent { *; }
-keep class com.zerostudio.idea.zerostudio.ide.debugger.host.HostAttachAgentBootstrap { *; }
-keep class com.zerostudio.idea.zerostudio.ide.debugger.host.HostAttachAgentBridge { *; }
-keep class com.zerostudio.idea.zerostudio.ide.debugger.host.HostPluginService { *; }
-keep class com.zerostudio.idea.zerostudio.ide.debugger.host.HostSocksServer { *; }
# 子项目 3.4 Socks 子路径: Shizuku 13+ 反射加载的 user service
-keep class com.zerostudio.idea.zerostudio.ide.debugger.host.IdeShizukuSocksUserService { *; }
