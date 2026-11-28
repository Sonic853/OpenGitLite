package com.Sonic853.OpenGit.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import com.Sonic853.OpenGit.data.GitFile;
import java.util.Comparator;

public class FileComparator implements Comparator<GitFile> {
    private final int mSortDirection;
    private final int mSortType;
    public static int SORT_NAME = 0;
    public static int SORT_DATE = 1;
    public static int SORT_SIZE = 2;
    public static int SORT_TYPE = 3;
    public static int SORT_UP = 0;
    public static int SORT_DOWN = 1;

    public FileComparator(int sortType, int sortDirection) {
        this.mSortType = sortType;
        this.mSortDirection = sortDirection;
    }

    public static Comparator<GitFile> getPreferedComparator(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return new FileComparator(prefs.getInt("pref_sort_type", SORT_NAME), prefs.getInt("pref_sort_dir", SORT_DOWN));
    }

    @Override
    public int compare(GitFile lhs, GitFile rhs) {
        if (lhs.isDirectory() && !rhs.isDirectory()) {
            return -1;
        }
        if (!lhs.isDirectory() && rhs.isDirectory()) {
            return 1;
        }
        if (this.mSortType == SORT_NAME) {
            return compareName(lhs, rhs) * (this.mSortDirection != SORT_DOWN ? -1 : 1);
        }
        if (this.mSortType == SORT_DATE) {
            return compareDate(lhs, rhs) * (this.mSortDirection != SORT_DOWN ? -1 : 1);
        }
        if (this.mSortType == SORT_SIZE) {
            return compareSize(lhs, rhs) * (this.mSortDirection != SORT_DOWN ? -1 : 1);
        }
        if (this.mSortType == SORT_TYPE) {
            return compareType(lhs, rhs) * (this.mSortDirection != SORT_DOWN ? -1 : 1);
        }
        return 0;
    }

    private int compareName(GitFile lhs, GitFile rhs) {
        return lhs.getFile().compareTo(rhs.getFile());
    }

    private int compareDate(GitFile lhs, GitFile rhs) {
        if (lhs.getFile().lastModified() == rhs.getFile().lastModified()) {
            return compareName(lhs, rhs);
        }
        return lhs.getFile().lastModified() < rhs.getFile().lastModified() ? 1 : -1;
    }

    private int compareSize(GitFile lhs, GitFile rhs) {
        if (lhs.getFile().length() == rhs.getFile().length()) {
            return compareName(lhs, rhs);
        }
        return lhs.getFile().length() < rhs.getFile().length() ? 1 : -1;
    }

    private int compareType(GitFile lhs, GitFile rhs) {
        String left = getExtension(lhs);
        String right = getExtension(rhs);
        return left.equals(right) ? compareName(lhs, rhs) : left.compareTo(right);
    }

    private String getExtension(GitFile file) {
        String name = file.getName().toString();
        int index = name.lastIndexOf(46);
        return index == -1 ? "" : name.substring(index);
    }
}
