package com.Sonic853.OpenGit.utils;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.eclipse.jgit.util.FS;

public class FileUtils {
    public static File[] searchFiles(File folder, String search, File gitFile) {
        Set<File> dirs = new HashSet<>();
        return searchFiles(folder, search.toLowerCase(), dirs, gitFile);
    }

    private static File[] searchFiles(File folder, String search, Set<File> alreadySearched, File gitFile) {
        Set<File> files = new HashSet<>();
        if (alreadySearched.contains(folder)) {
            return new File[0];
        }
        alreadySearched.add(folder);
        File[] children = folder.listFiles();
        if (children == null) {
            return new File[0];
        }
        for (File file : children) {
            if (!file.equals(gitFile)) {
                if (file.getName().toLowerCase().contains(search)) {
                    files.add(file);
                }
                if (FS.DETECTED.isDirectory(file)) {
                    Collections.addAll(files, searchFiles(file, search, alreadySearched, gitFile));
                }
            }
        }
        return (File[]) files.toArray(new File[0]);
    }

    public static void deleteTree(File path) throws IOException {
        org.eclipse.jgit.util.FileUtils.delete(path,
                org.eclipse.jgit.util.FileUtils.RECURSIVE | org.eclipse.jgit.util.FileUtils.SKIP_MISSING);
    }
}
