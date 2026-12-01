package com.Sonic853.OpenGit.compat;

import com.jcraft.jsch.ChannelExec;

/** Preserves the output and status of SSH commands that finish during channel setup. */
public final class SshExecChannel {
    private SshExecChannel() {}

    public static boolean hasStarted(ChannelExec channel) {
        return channel.isConnected() || channel.getExitStatus() >= 0;
    }
}
