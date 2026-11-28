package com.Sonic853.OpenGit.data;

public class DiffLine {
    private String mText;

    public DiffLine(String text) {
        this.mText = text;
    }

    public String getLineText() {
        return this.mText;
    }

    public boolean isAddition() {
        return this.mText.startsWith("+");
    }

    public boolean isDeletion() {
        return this.mText.startsWith("-");
    }

    public boolean isHeader() {
        return this.mText.startsWith("@@");
    }
}
