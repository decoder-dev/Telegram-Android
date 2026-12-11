package org.telegram.tgnet;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ServiceMessageConstructorsTest {

    @Test
    public void rpcResultIsNotAnUpdatesConstructor() {
        assertTrue(ServiceMessageConstructors.isServiceConstructor(0xf35c6d01));
        assertTrue(ServiceMessageConstructors.isServiceConstructor(0xcd78e586));
        assertTrue(ServiceMessageConstructors.isServiceConstructor(0xd18be2ef));
    }

    @Test
    public void aRealUpdatesConstructorIsLeftAlone() {
        // updates#74ae4240
        assertFalse(ServiceMessageConstructors.isServiceConstructor(0x74ae4240));
        assertFalse(ServiceMessageConstructors.isServiceConstructor(0));
    }
}
