package dev.claude.hopperplus.gametest;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/** Marks notes in the GameTest log (grep "[CHP-TEST]"). */
final class CreateHopperPlusTestLog {
    private static final Logger LOG = LogUtils.getLogger();
    static void note(String s) { LOG.info("[CHP-TEST] {}", s); }
    private CreateHopperPlusTestLog() {}
}
