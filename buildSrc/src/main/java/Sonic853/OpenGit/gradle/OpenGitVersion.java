package com.Sonic853.OpenGit.gradle;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keeps the Gradle version code and the GitHub release allocator in sync. */
public final class OpenGitVersion {
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern VERSION = Pattern.compile("([0-9]{4}\\.[0-9]{2}\\.[0-9]{2})(?:p([1-9][0-9]{0,4}))?");
    private static final LocalDate EPOCH = LocalDate.of(2020, 1, 1);
    private static final int PATCHES_PER_DAY = 65_536;

    private OpenGitVersion() {}

    public static String beijingDate() {
        return LocalDate.now(BEIJING).format(DATE);
    }

    public static int code(String version) {
        Matcher match = VERSION.matcher(version);
        if (!match.matches()) {
            throw new IllegalArgumentException("Expected yyyy.MM.dd or yyyy.MM.ddpN: " + version);
        }
        long days = ChronoUnit.DAYS.between(EPOCH, LocalDate.parse(match.group(1), DATE));
        int patch = match.group(2) == null ? 0 : Integer.parseInt(match.group(2));
        long code = 10_000_000L + days * PATCHES_PER_DAY + patch;
        if (days < 0 || patch >= PATCHES_PER_DAY || code > 2_100_000_000L) {
            throw new IllegalArgumentException("Date or patch outside Android versionCode range: " + version);
        }
        return (int) code;
    }

    private static String nextRelease(String day, BufferedReader tags) throws IOException {
        if (day.length() != 10) {
            throw new IllegalArgumentException("Expected a Beijing date without a patch");
        }
        int base = code(day);
        Pattern sameDay = Pattern.compile(Pattern.quote(day) + "(?:p[1-9][0-9]*)?");
        int highest = -1;
        for (String tag; (tag = tags.readLine()) != null; ) {
            if (sameDay.matcher(tag).matches()) {
                highest = Math.max(highest, code(tag) - base);
            }
        }
        String version = highest < 0 ? day : day + "p" + (highest + 1);
        code(version);
        return version;
    }

    /** Reads one occupied tag or release name per line. */
    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected one Beijing date");
        }
        try (BufferedReader tags = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            System.out.println(nextRelease(args[0], tags));
        }
    }
}
