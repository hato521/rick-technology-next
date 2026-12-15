package cn.zzydd.mcmod.rick_technology.logging;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.logging.log4j.LogManager;

/** Run in a fresh JVM per physical side. Exercises the production file sink and the game's Log4j context. */
public final class DiagnosticsTest {
    public static void main(String[] args) throws Exception {
        var directory = Files.createTempDirectory(Path.of(args[0]), "diagnostics-");
        String side = args[1];
        Diagnostics.initialize(directory, side);
        var game = LogManager.getLogger("net.minecraft.server.MinecraftServer");
        Diagnostics.debug("quiet-debug-absent");
        Diagnostics.info("quiet-info-absent");
        Diagnostics.warn("quiet-warning-absent");
        Diagnostics.error("quiet-error-present {}", 17, new IllegalStateException("root-cause-17"));
        Diagnostics.fatal("quiet-fatal-present");
        var exception = new IllegalStateException("server wrapper");
        var nested = new IllegalArgumentException("nested-cause");
        nested.setStackTrace(new StackTraceElement[] {new StackTraceElement(
                "cn.zzydd.mcmod.rick_technology.portal.PortalEntity", "tick", "PortalEntity.java", 3)});
        exception.addSuppressed(nested);
        game.error("game-base-error-present", exception);
        game.warn("rick_technology game-warning-quiet-absent");
        game.error("rick_technology_addon unrelated-addon-absent");
        game.error("rick_technology_btc unrelated-btc-absent");
        game.error("unrelated-report-absent -- System Details -- rick_technology");
        Diagnostics.setDebug(true);
        Diagnostics.debug("detail-debug-present");
        Diagnostics.info("detail-info-present");
        Diagnostics.warn("detail-warning-present");
        game.warn("rick_technology game-warning-present");
        Diagnostics.setDebug(false);
        Diagnostics.warn("reload-warning-absent");
        Diagnostics.error("reload-error-present");
        Path file;
        try (var paths = Files.list(directory)) { file = paths.filter(Files::isRegularFile).findFirst().orElseThrow(); }
        String body = Files.readString(file);
        for (String expected : new String[]{"quiet-error-present 17", "quiet-fatal-present", "java.lang.IllegalStateException: root-cause-17",
                "DiagnosticsTest.main", "game-base-error-present", "nested-cause", "detail-debug-present", "detail-info-present",
                "detail-warning-present", "game-warning-present", "reload-error-present", "[" + side + "/main/ERROR]"}) {
            require(body.contains(expected), expected);
        }
        require(!body.contains("-absent"), "quiet and attribution filters");
        require(body.indexOf("game-base-error-present") == body.lastIndexOf("game-base-error-present"), "duplicate game forwarding");
        var clock = java.time.Clock.fixed(java.time.Instant.parse("2026-11-28T00:00:00Z"), java.time.ZoneOffset.UTC);
        try (var first = ModFileLog.open(directory, side, true, clock); var second = ModFileLog.open(directory, side, false, clock)) {
            require(!first.file().equals(second.file()), "same-second logs have independent files");
            String payload = "L".repeat(220_000);
            for (int i=0; i<30; i++) first.logger().debug(payload);
            first.logger().error("rollover-remaining-tail");
            try (var paths = Files.list(directory)) {
                require(paths.filter(path -> path.getFileName().toString().contains("-part-")).count()==ModFileLog.ARCHIVES, "three rolling parts");
            }
            require(Files.readString(first.file()).contains("rollover-remaining-tail"), "writer remains live after rollover");
        }
        System.out.println("PASS base diagnostics " + side + " levels, live debug changes, scoped Forge capture, stack preservation, unique sessions and 3x1MiB rotation");
    }

    private static void require(boolean match, String description) {
        if (!match) throw new AssertionError(description);
    }
}
