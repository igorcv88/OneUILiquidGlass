package io.github.igorcv88.oneuiliquidglass.hooks;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.github.igorcv88.oneuiliquidglass.Config;

public final class QuickToolsHooksTest {
    @Test public void admitsOnlyTheMainOneHandOperationProcess() {
        String pkg = Config.QUICK_TOOLS_PACKAGE;
        assertTrue(QuickToolsHooks.admits(pkg, pkg));
        assertFalse(QuickToolsHooks.admits(pkg, pkg + ":remote"));
        assertFalse(QuickToolsHooks.admits(pkg + ".other", pkg));
        assertFalse(QuickToolsHooks.admits("com.android.systemui", "com.android.systemui"));
        assertFalse(QuickToolsHooks.admits(null, pkg));
    }
}
