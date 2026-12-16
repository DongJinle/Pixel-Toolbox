package net.codex.pixel.edgedual;

final class Boot {
    static void start(Host h, ClassLoader cl, boolean tripped) { new net.codex.pixel.edgedual.core.Core().start(h, cl, tripped); }
}
