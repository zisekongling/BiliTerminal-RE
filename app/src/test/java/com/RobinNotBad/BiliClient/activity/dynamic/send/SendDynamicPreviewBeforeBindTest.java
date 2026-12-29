package com.RobinNotBad.BiliClient.activity.dynamic.send;

import org.junit.Test;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Regression for the pre-layout path, independent of an emulator.
 * The actual Activity method is exercised with its View fields still null;
 * the device test covers AndroidX result delivery, binding and selection UI. */
public class SendDynamicPreviewBeforeBindTest {
    @Test public void renderWhileViewsUnboundDoesNotThrow() throws Exception {
        // JVM-only allocation: Activity constructors in the mock Android SDK
        // throw. No framework method should be needed before views are bound.
        Class<?> allocatorClass = Class.forName("sun.misc.Unsafe");
        Field singleton = allocatorClass.getDeclaredField("theUnsafe");
        singleton.setAccessible(true);
        Object page = allocatorClass.getMethod("allocateInstance", Class.class)
                .invoke(singleton.get(null), SendDynamicActivity.class);
        Method render = SendDynamicActivity.class.getDeclaredMethod("renderPicsPreview");
        render.setAccessible(true);
        render.invoke(page);
    }
}
