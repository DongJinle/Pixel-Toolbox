package net.codex.nativeclone;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import dalvik.system.BaseDexClassLoader;

/** Starts su. Both the SIM page and the clone page go through here. */
public final class Su {
    private Su() {
    }

    /**
     * Runs a builder whose command starts with "su". On Android 17 QPR2 older KernelSU versions miss the system call
     * libc now uses, and su is reported as missing even though root was granted. libsu.so (see tools/mksu.py) uses the
     * previous call; it is only tried when the normal way fails.
     */
    public static Process start(ProcessBuilder builder) throws IOException {
        try {
            return builder.start();
        } catch (IOException missing) {
            String helper = ((BaseDexClassLoader) Su.class.getClassLoader()).findLibrary("su");
            if (helper == null) throw missing;
            List<String> command = new ArrayList<>(builder.command());
            command.set(0, helper);
            return builder.command(command).start();
        }
    }
}
