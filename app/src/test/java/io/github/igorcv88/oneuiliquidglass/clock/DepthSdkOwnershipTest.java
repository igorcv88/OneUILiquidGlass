package io.github.igorcv88.oneuiliquidglass.clock;

import org.junit.Test;
import static org.junit.Assert.*;

public class DepthSdkOwnershipTest {
    @Test public void editorAndNativeCaptureHavePriority() {
        DepthSdkOwnership owner = new DepthSdkOwnership();
        Object engine = new Object(), activity = new Object();
        owner.editorOpened(activity);
        assertNull(owner.begin(engine));
        long nativeSession = owner.nativeClaim(engine);
        owner.editorClosed(activity);
        assertNull(owner.begin(engine));
        owner.nativeReleased(engine, nativeSession);
        DepthSdkOwnership.Lease lease = owner.begin(engine);
        assertNotNull(lease);
        assertTrue(owner.mayContinue(lease));
        assertNull(owner.begin(engine));
        owner.end(lease);
        assertTrue(owner.available());
    }

    @Test public void lateNativeClaimRevokesModuleReleaseAuthority() {
        DepthSdkOwnership owner = new DepthSdkOwnership();
        Object engine = new Object();
        DepthSdkOwnership.Lease lease = owner.begin(engine);
        long nativeSession = owner.nativeClaim(engine);
        assertFalse(owner.mayContinue(lease));
        assertFalse(owner.owns(lease));
        owner.end(lease);
        assertNull(owner.begin(engine));
        owner.nativeReleased(engine, nativeSession);
        assertTrue(owner.available());
    }

    @Test public void staleReleaseDoesNotClearNewerNativeSession() {
        DepthSdkOwnership owner = new DepthSdkOwnership();
        Object engine = new Object();
        long first = owner.nativeClaim(engine);
        long next = owner.nativeClaim(engine);
        owner.nativeReleased(engine, first);
        assertNull(owner.begin(engine));
        owner.nativeReleased(engine, next);
        assertTrue(owner.available());
    }

    @Test public void editorOpeningStopsCaptureButDoesNotGiveNativeAnUnclaimedEngine() {
        DepthSdkOwnership owner = new DepthSdkOwnership();
        Object engine = new Object(), editor = new Object();
        DepthSdkOwnership.Lease lease = owner.begin(engine);
        owner.editorOpened(editor);
        assertFalse(owner.mayContinue(lease));
        assertTrue(owner.owns(lease));
        owner.end(lease);
        owner.editorClosed(editor);
        assertTrue(owner.available());
    }
}
