package org.telegram.banana;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.Assert.*;

/** Exercises service ownership without starting a native engine or using an account. */
public class WidgetResourceLifetimeTest {
    @Test
    public void warmupExpiresWithoutUnbindingALiveProcess() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Field maxProcesses = null;
            int oldMaxProcesses = -1;
            Object engine = null;
            BindingContext context = new BindingContext();
            try {
                maxProcesses = Class.forName("org.telegram.utils.twidget.WidgetRemoteEngine").getDeclaredField("debugMaxProcesses");
                maxProcesses.setAccessible(true);
                oldMaxProcesses = maxProcesses.getInt(null);
                maxProcesses.setInt(null, 2);
                engine = engine();
                invoke(engine, "prewarm", new Class<?>[]{Context.class}, context);
                invoke(engine, "prewarm", new Class<?>[]{Context.class}, context);
                assertEquals(1, context.binds);
                java.util.ArrayList<?> processes = (java.util.ArrayList<?>) field(engine, "processes");
                assertEquals(1, processes.size());
                Object process = processes.get(0);
                assertEquals(0, field(process, "live"));
                Handler main = (Handler) field(engine, "main");
                Runnable expiry = (Runnable) field(engine, "endPrewarm");
                assertTrue("Warmup must have a bounded lifetime", main.hasCallbacks(expiry));
                expiry.run();
                assertEquals(1, context.unbinds);
                assertTrue(processes.isEmpty());
                assertFalse(main.hasCallbacks(expiry));

                invoke(engine, "prewarm", new Class<?>[]{Context.class}, context);
                process = processes.get(0);
                set(process, "live", 1);
                expiry.run();
                assertEquals(1, context.unbinds);
                assertEquals(1, processes.size());
                set(process, "live", 0);
                invoke(engine, "releasePrewarm", new Class<?>[0]);
                assertEquals(2, context.unbinds);
                assertTrue(processes.isEmpty());
            } catch (Exception error) {
                throw new AssertionError(error);
            } finally {
                if (engine != null) {
                    try {
                        java.util.ArrayList<?> processes = (java.util.ArrayList<?>) field(engine, "processes");
                        for (Object process : processes) set(process, "live", 0);
                        invoke(engine, "background", new Class<?>[0]);
                        Handler main = (Handler) field(engine, "main");
                        main.removeCallbacks((Runnable) field(engine, "endPrewarm"));
                    } catch (Exception ignored) {
                    }
                }
                if (maxProcesses != null) {
                    try {
                        maxProcesses.setInt(null, oldMaxProcesses);
                    } catch (IllegalAccessException ignored) {
                    }
                }
            }
        });
    }

    @Test
    public void completedOrRejectedLargeArgumentsDoNotKeepTheirPeakBuffer() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try {
                Object engine = engine();
                Class<?> processType = Class.forName(engine.getClass().getName() + "$EngineProcess");
                Constructor<?> processConstructor = processType.getDeclaredConstructor(engine.getClass(),
                        int.class, boolean.class, boolean.class);
                processConstructor.setAccessible(true);
                Object process = processConstructor.newInstance(engine, 1, false, false);
                Class<?> clientType = Class.forName(engine.getClass().getName() + "$Client");
                Constructor<?> constructor = clientType.getDeclaredConstructor(engine.getClass(), processType,
                        Class.forName("org.telegram.utils.twidget.WidgetSandboxBackend"));
                constructor.setAccessible(true);
                Object client = constructor.newInstance(engine, process, null);
                byte[] part = new byte[128 * 1024];
                Arrays.fill(part, (byte) 42);
                invoke(client, "part", new Class<?>[]{byte[].class}, part);
                Object peakBuffer = field(client, "large");
                assertArrayEquals(part, (byte[]) invoke(client, "large", new Class<?>[]{byte[].class}, (Object) null));
                assertNotSame("A completed large frame must release the client's peak scratch allocation",
                        peakBuffer, field(client, "large"));
                assertEquals(0, ((java.io.ByteArrayOutputStream) field(client, "large")).size());
                invoke(client, "part", new Class<?>[]{byte[].class}, part);
                peakBuffer = field(client, "large");
                try {
                    invoke(client, "part", new Class<?>[]{byte[].class}, (Object) null);
                    fail("A null chunk must be rejected");
                } catch (java.lang.reflect.InvocationTargetException expected) {
                    assertTrue(expected.getCause() instanceof IllegalStateException);
                }
                assertNotSame(peakBuffer, field(client, "large"));
                assertArrayEquals(new byte[0], (byte[]) invoke(client, "large", new Class<?>[]{byte[].class}, (Object) null));
            } catch (Exception error) {
                throw new AssertionError(error);
            }
        });
    }

    private static Object engine() throws Exception {
        Constructor<?> constructor = Class.forName("org.telegram.utils.twidget.WidgetRemoteEngine").getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class BindingContext extends ContextWrapper {
        int binds, unbinds;
        BindingContext() { super(InstrumentationRegistry.getInstrumentation().getTargetContext()); }
        @Override public Context getApplicationContext() { return this; }
        @Override public boolean bindService(Intent intent, ServiceConnection connection, int flags) { binds++; return true; }
        @Override public boolean bindIsolatedService(Intent intent, int flags, String instanceName,
                java.util.concurrent.Executor executor, ServiceConnection connection) { binds++; return true; }
        @Override public void unbindService(ServiceConnection connection) { unbinds++; }
    }
}
