# LSPosed loads this class by name from META-INF/xposed/java_init.list.
-keep,allowoptimization public class local.wetypemiuix.hook.WeTypeModule {
    public <init>();
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam);
    public void onPackageReady(io.github.libxposed.api.XposedModuleInterface$PackageReadyParam);
    public void onSystemServerStarting(io.github.libxposed.api.XposedModuleInterface$SystemServerStartingParam);
}

-dontwarn io.github.libxposed.annotation.**

# DexKit resolves its JNI entry points by their published class and method names.
-keep class org.luckypray.dexkit.** { *; }
