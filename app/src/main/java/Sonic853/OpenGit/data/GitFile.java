package com.Sonic853.OpenGit.data;

import java.io.File;
import java.util.HashSet;
import java.util.Set;
import org.eclipse.jgit.util.FS;

public class GitFile {
    public static final String ADDED = "added";
    public static final String CHANGED = "changed";
    public static final String COMMITED = "commited";
    public static final String CONFLICTING = "conflicting";
    public static final String IGNORED = "ignored";
    public static final String MISSING = "missing";
    public static final String MODIFIED = "modified";
    public static final String REMOVED = "removed";
    public static final String UNCOMMITED = "uncommited";
    public static final String UNTRACKED = "untracked";
    public static final String UNTRACKED_NOT_REMOVED = "untracked not removed";

    public enum LfsState {
        NONE, LOCAL_CONTENT, CACHED_POINTER, REMOTE_POINTER, UNMATCHED_POINTER
    }

    private File mFile;
    private Set<String> mStates;
    private LfsState mLfsState = LfsState.NONE;

    public GitFile(File file, Set<String> states) {
        this.mFile = file;
        this.mStates = states;
    }

    public GitFile(File file, String state) {
        this.mFile = file;
        this.mStates = new HashSet<>();
        this.mStates.add(state);
    }

    public CharSequence getName() {
        return this.mFile.getName();
    }

    public boolean isDirectory() {
        return FS.DETECTED.isDirectory(mFile);
    }

    public File getFile() {
        return this.mFile;
    }

    public Set<String> getStates() {
        return this.mStates;
    }

    public LfsState getLfsState() {
        return mLfsState;
    }

    public void setLfsState(LfsState state) {
        mLfsState = state;
    }

    public boolean hasState(String state) {
        return this.mStates.contains(state);
    }

    public boolean isStageable() {
        return isStageable(this.mStates);
    }

    public boolean isUnstageable() {
        return isUnstageable(this.mStates);
    }

    public boolean isRevertable() {
        return isRevertable(this.mStates);
    }

    public boolean isDiffable() {
        return isDiffable(this.mStates);
    }

    public boolean isBlameable() {
        return isBlameable(this.mStates);
    }

    public static boolean isStageable(Set<String> states) {
        return states.contains("conflicting") || states.contains("modified") || states.contains("untracked not removed");
    }

    public static boolean isUnstageable(Set<String> states) {
        return states.contains("changed") || states.contains("added") || states.contains("removed");
    }

    public static boolean isRemovable(Set<String> states) {
        return states.contains("commited") || states.contains("added") || states.contains("modified") || states.contains("changed") || states.contains("conflicting") || states.contains("missing");
    }

    public static boolean isDeletable(Set<String> states) {
        return states.contains("added") || states.contains("modified") || states.contains("changed") || states.contains("removed") || states.contains("conflicting") || states.contains("ignored") || states.contains("untracked") || states.contains("uncommited") || states.contains("commited");
    }

    public static boolean isRevertable(Set<String> states) {
        return states.contains("missing") || states.contains("modified");
    }

    public static boolean isDiffable(Set<String> states) {
        return states.contains("modified") || states.contains("changed") || states.contains("added") || states.contains("removed");
    }

    public static boolean isBlameable(Set<String> states) {
        return states.size() == 1 && states.contains("commited");
    }
}
