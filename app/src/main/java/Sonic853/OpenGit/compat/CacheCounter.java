package com.Sonic853.OpenGit.compat;

import java.util.concurrent.atomic.AtomicLong;

/** LongAdder operations used by JGit's WindowCache, including concurrent pack readers on API 23. */
public final class CacheCounter extends AtomicLong {
    public void increment() { incrementAndGet(); }
    public void add(long delta) { addAndGet(delta); }
    public long sum() { return get(); }
    public void reset() { set(0); }
}
