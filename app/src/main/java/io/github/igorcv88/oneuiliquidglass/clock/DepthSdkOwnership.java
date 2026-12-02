package io.github.igorcv88.oneuiliquidglass.clock;
import java.util.IdentityHashMap;
import java.util.Map;

/** Native work always wins; no native caller waits on this state. */
final class DepthSdkOwnership {
    private final Map<Object, Long> nativeSessions = new IdentityHashMap<>();
    private final Map<Object, Boolean> editors = new IdentityHashMap<>();
    private long serial;
    private Lease active;
    record Lease(Object engine, long serial) {}
    synchronized void editorOpened(Object activity) { editors.put(activity, true); }
    synchronized void editorClosed(Object activity) { editors.remove(activity); }
    synchronized boolean available() { return editors.isEmpty() && nativeSessions.isEmpty() && active == null; }
    synchronized long nativeClaim(Object engine) {
        long token = ++serial;
        nativeSessions.put(engine, token);
        return token;
    }
    synchronized void nativeReleased(Object engine, long token) {
        if (java.util.Objects.equals(nativeSessions.get(engine), token)) nativeSessions.remove(engine);
    }
    synchronized Lease begin(Object engine) {
        if (!available()) return null;
        return active = new Lease(engine, serial);
    }
    synchronized boolean mayContinue(Lease lease) {
        return owns(lease) && editors.isEmpty() && nativeSessions.isEmpty();
    }
    synchronized boolean owns(Lease lease) {
        return lease != null && active == lease && lease.serial == serial;
    }
    synchronized void end(Lease lease) {
        if (active == lease) active = null;
    }
}
