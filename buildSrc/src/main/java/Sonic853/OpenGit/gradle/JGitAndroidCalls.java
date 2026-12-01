package com.Sonic853.OpenGit.gradle;

import com.android.build.api.instrumentation.AsmClassVisitorFactory;
import com.android.build.api.instrumentation.ClassContext;
import com.android.build.api.instrumentation.ClassData;
import com.android.build.api.instrumentation.InstrumentationParameters;
import java.util.Set;
import java.util.Map;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** Adapts JGit's JDK calls and JSch's EC parameter lookup for older Android versions. */
public abstract class JGitAndroidCalls implements AsmClassVisitorFactory<InstrumentationParameters.None> {
    private static final String JAVA = "com/Sonic853/OpenGit/compat/";
    private static final String BRIDGE = JAVA + "AndroidFileAccess";
    private static final String JSCH_ECDSA = "com.jcraft.jsch.jce.SignatureECDSAN";
    private static final String JSCH_PROCESS = "org.eclipse.jgit.transport.ssh.jsch.JschSession$JschProcess";
    private static final String CHANNEL_EXEC = "com/jcraft/jsch/ChannelExec";
    private static final String WORKING_TREE = "org/eclipse/jgit/treewalk/WorkingTreeIterator";
    private static final String FUTURE = "java/util/concurrent/CompletableFuture";
    private static final Set<String> INPUT_STREAMS = Set.of("java/io/InputStream",
            "org/eclipse/jgit/util/io/SilentFileInputStream");
    private static final Set<String> FILE_OPERATIONS = Set.of(
            "move", "createFile", "delete", "deleteIfExists", "createLink", "createSymbolicLink",
            "readSymbolicLink", "exists", "isDirectory", "isRegularFile", "isSymbolicLink",
            "readAttributes", "getLastModifiedTime", "getPosixFilePermissions", "setPosixFilePermissions");

    @Override
    public boolean isInstrumentable(ClassData data) {
        String name = data.getClassName();
        return name.startsWith("org.eclipse.jgit.") || JSCH_ECDSA.equals(name);
    }

    @Override
    public ClassVisitor createClassVisitor(ClassContext context, ClassVisitor next) {
        String className = context.getCurrentClassData().getClassName();
        if (JSCH_ECDSA.equals(className)) {
            // Both setPubKey (SSH host) and setPrvKey (client identity) resolve named EC parameters.
            return new ClassRemapper(next, new SimpleRemapper(
                    "java/security/AlgorithmParameters", JAVA + "SshEcParameters"));
        }
        boolean lockFile = className.equals("org.eclipse.jgit.internal.storage.file.LockFile");
        // JGit uses these Java 8 types internally; Android 6 has neither.
        ClassVisitor types = new ClassRemapper(next, new SimpleRemapper(Map.of(
                "java/util/concurrent/atomic/LongAdder", JAVA + "CacheCounter",
                FUTURE, "java9/util/concurrent/CompletableFuture")));
        return new ClassVisitor(Opcodes.ASM9, types) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor target = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (className.equals("org.eclipse.jgit.util.FileUtils") && name.equals("getFileAttributesPosix")) {
                    // Keep JGit's package-private FS.Attributes constructor and IOException handling in JGit.
                    return new MethodNode(api, access, name, descriptor, signature, exceptions) {
                        @Override public void visitEnd() {
                            replacePosixViewRead(this);
                            accept(target);
                        }
                    };
                }
                boolean startingSshCommand = JSCH_PROCESS.equals(className) && "<init>".equals(name);
                boolean checkingWorkTree = className.equals("org.eclipse.jgit.treewalk.WorkingTreeIterator")
                        && name.equals("isModified");
                return new MethodVisitor(api, target) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean itf) {
                        if (owner.equals("java/nio/file/Files") && FILE_OPERATIONS.contains(method)) {
                            owner = BRIDGE;
                        } else if (lockFile && owner.equals("org/eclipse/jgit/util/FileUtils") && method.equals("rename")) {
                            owner = BRIDGE;
                            method = "commitLock";
                        } else if (INPUT_STREAMS.contains(owner) && (method.equals("readNBytes") || method.equals("readAllBytes"))) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, JAVA + "StreamReads", method,
                                    "(Ljava/io/InputStream;" + desc.substring(1), false);
                            return;
                        } else if (owner.equals(FUTURE) && method.equals("supplyAsync")) {
                            owner = JAVA + "GitFutures";
                        } else if (owner.equals(FUTURE) && method.equals("exceptionally")) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, JAVA + "GitFutures", method,
                                    "(L" + FUTURE + ";" + desc.substring(1), false);
                            return;
                        } else if (checkingWorkTree && owner.equals(WORKING_TREE) && method.equals("compareMetadata")) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, "com/Sonic853/OpenGit/utils/GitLfs",
                                    "compareWorkTreeMetadata", "(L" + WORKING_TREE + ";" + desc.substring(1), false);
                            return;
                        } else if (startingSshCommand && owner.equals(CHANNEL_EXEC)
                                && method.equals("isConnected") && desc.equals("()Z")) {
                            // A one-shot SSH command can exit while JSch is still returning from connect().
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, JAVA + "SshExecChannel", "hasStarted",
                                    "(L" + CHANNEL_EXEC + ";)Z", false);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, method, desc, itf);
                    }
                };
            }
        };
    }

    /** Replace path.getFileSystem().provider().getFileAttributeView(...).readAttributes(). */
    private static void replacePosixViewRead(MethodNode method) {
        AbstractInsnNode start = null;
        for (AbstractInsnNode node : method.instructions.toArray()) {
            if (!(node instanceof MethodInsnNode call)) {
                continue;
            }
            if (call.owner.equals("java/nio/file/Path") && call.name.equals("getFileSystem")) {
                start = call;
            } else if (start != null && call.owner.equals("java/nio/file/attribute/PosixFileAttributeView")
                    && call.name.equals("readAttributes")) {
                for (AbstractInsnNode current = start; current != call; ) {
                    AbstractInsnNode next = current.getNext();
                    if (current.getOpcode() >= 0) {
                        method.instructions.remove(current);
                    }
                    current = next;
                }
                method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, BRIDGE, "readGitPosixAttributes",
                        "(Ljava/nio/file/Path;)Ljava/nio/file/attribute/PosixFileAttributes;", false));
                return;
            }
        }
        throw new IllegalStateException("JGit FileUtils.getFileAttributesPosix no longer uses the expected POSIX view");
    }
}
