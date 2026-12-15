package local.wetypemiuix

import android.content.Context
import com.android.server.inputmethod.InputMethodManagerServiceImpl
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Executable
import java.lang.reflect.Proxy
import local.wetypemiuix.hook.WeTypeModule
import org.junit.Assert.assertEquals
import org.junit.Test

class MiuiSystemHookTest {
    @Test
    fun staticScopeIncludesSystemClipboardProviderAndWeType() {
        val scope = requireNotNull(javaClass.classLoader?.getResourceAsStream("META-INF/xposed/scope.list"))
            .bufferedReader().useLines { lines -> lines.filter(String::isNotBlank).toList() }
        assertEquals(listOf("system", "com.miui.phrase", "com.tencent.wetype"), scope)
    }

    @Test
    fun systemServerRegistersScopedCustomImePermissionWhenClipboardServiceIsAbsent() {
        val hooks = linkedMapOf<Executable, XposedInterface.Hooker>()
        val framework = proxy<XposedInterface> { method, arguments ->
            when (method) {
                "getFrameworkProperties" -> XposedInterface.PROP_CAP_SYSTEM
                "hook" -> {
                    val target = arguments.single() as Executable
                    proxy<XposedInterface.HookBuilder> { builderMethod, builderArguments ->
                        check(builderMethod == "intercept") { builderMethod }
                        hooks[target] = builderArguments.single() as XposedInterface.Hooker
                        proxy<XposedInterface.HookHandle> { handleMethod, _ ->
                            when (handleMethod) {
                                "getExecutable" -> target
                                "unhook" -> Unit
                                else -> error(handleMethod)
                            }
                        }
                    }
                }
                "log" -> Unit
                else -> error(method)
            }
        }
        val module = WeTypeModule()
        module.attachFramework(framework, Runnable {})
        val classLoader = requireNotNull(InputMethodManagerServiceImpl::class.java.classLoader)
        val param = proxy<XposedModuleInterface.SystemServerStartingParam> { method, _ ->
            when (method) {
                "getClassLoader", "getDefaultClassLoader" -> classLoader
                else -> error(method)
            }
        }

        module.onSystemServerStarting(param)

        val expected = InputMethodManagerServiceImpl::class.java.getDeclaredMethod(
            "isCallingBetweenCustomIME",
            Context::class.java,
            Int::class.javaPrimitiveType,
        )
        assertEquals(listOf(expected), hooks.keys.toList())
    }

    private inline fun <reified T> proxy(crossinline dispatch: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, arguments ->
            dispatch(method.name, arguments ?: emptyArray())
        } as T
}
