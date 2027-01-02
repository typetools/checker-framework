// @below-java21-jdk-skip-test

// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// A record pattern invokes the accessor of each record component on the matched value, so the
// matched value must satisfy the accessor's receiver type, as for an explicit invocation.

import org.checkerframework.checker.lock.qual.GuardSatisfied;
import org.checkerframework.checker.lock.qual.GuardedBy;
import org.checkerframework.checker.lock.qual.MayReleaseLocks;

public class RecordPatternAccessorReceiver {

  final Object lock = new Object();

  record DefaultReceiver(int i) {}

  record GuardSatisfiedReceiver(int i) {
    @Override
    public int i(@GuardSatisfied GuardSatisfiedReceiver this) {
      return i;
    }
  }

  void unguarded(DefaultReceiver d, GuardSatisfiedReceiver g) {
    int fromD = d.i();
    if (d instanceof DefaultReceiver(int i)) {}
    int fromG = g.i();
    if (g instanceof GuardSatisfiedReceiver(int i)) {}
  }

  void guardedDefaultReceiver(@GuardedBy("lock") DefaultReceiver d) {
    synchronized (lock) {
      // :: error: [method.invocation]
      int fromD = d.i();
      // :: error: [method.invocation]
      if (d instanceof DefaultReceiver(int i)) {}
    }
  }

  void guardedGuardSatisfiedReceiver(@GuardedBy("lock") GuardSatisfiedReceiver g) {
    synchronized (lock) {
      int fromG = g.i();
      if (g instanceof GuardSatisfiedReceiver(int i)) {}
    }
  }

  void guardedGuardSatisfiedReceiverLockNotHeld(@GuardedBy("lock") GuardSatisfiedReceiver g) {
    // :: error: [lock.not.held]
    int fromG = g.i();
    // :: error: [lock.not.held]
    if (g instanceof GuardSatisfiedReceiver(int i)) {}
  }

  // The guard <self> denotes the matched expression `g`, not the record pattern.
  void guardedBySelf(final @GuardedBy("<self>") GuardSatisfiedReceiver g) {
    synchronized (g) {
      int fromG = g.i();
      if (g instanceof GuardSatisfiedReceiver(int i)) {}
      switch (g) {
        case GuardSatisfiedReceiver(int i) -> {}
      }
    }
    // :: error: [lock.not.held]
    int fromG = g.i();
    // :: error: [lock.not.held]
    if (g instanceof GuardSatisfiedReceiver(int i)) {}
  }

  record Outer(@GuardedBy("<self>") GuardSatisfiedReceiver inner) {}

  // In a nested record pattern, <self> denotes the value of the record component, which is the
  // result of the (deterministic) accessor `o.inner()`.
  void guardedBySelfNested(final Outer o) {
    synchronized (o.inner()) {
      if (o instanceof Outer(GuardSatisfiedReceiver(int i))) {}
    }
    synchronized (o) {
      // :: error: [lock.not.held]
      if (o instanceof Outer(GuardSatisfiedReceiver(int i))) {}
    }
  }

  record HasLock(int i) {
    static final Object LOCK = new Object();

    @Override
    public int i(@GuardSatisfied HasLock this) {
      return i;
    }
  }

  record ObjectOuter(@GuardedBy("<self>.LOCK") Object inner) {}

  // The declared type of the record component, Object, has no field `LOCK`, but the type that the
  // nested record pattern matches does.
  void guardedByFieldOfSelfNested(final ObjectOuter o) {
    synchronized (HasLock.LOCK) {
      if (o instanceof ObjectOuter(HasLock(int i))) {}
    }
    // :: error: [lock.not.held]
    if (o instanceof ObjectOuter(HasLock(int i))) {}
  }

  static final Object staticLock = new Object();

  record ReleasingOuter(
      @GuardedBy("RecordPatternAccessorReceiver.staticLock") GuardSatisfiedReceiver inner) {
    @Override
    @MayReleaseLocks
    public @GuardedBy("RecordPatternAccessorReceiver.staticLock") GuardSatisfiedReceiver inner() {
      return inner;
    }
  }

  // The accessor `inner()` may release the lock before the nested record pattern invokes the
  // accessor `i()`, so the lock is not known to be held.
  void releasingAccessor(ReleasingOuter o) {
    synchronized (staticLock) {
      // :: error: [lock.not.held]
      if (o instanceof ReleasingOuter(GuardSatisfiedReceiver(int i))) {}
    }
  }

  record Releasing(int a) {
    @Override
    @MayReleaseLocks
    public int a() {
      return a;
    }
  }

  record ReleasingFirst(
      Releasing r,
      @GuardedBy("RecordPatternAccessorReceiver.staticLock") GuardSatisfiedReceiver g) {}

  record ReleasingLast(
      @GuardedBy("RecordPatternAccessorReceiver.staticLock") GuardSatisfiedReceiver g,
      Releasing r) {}

  // The accessor `a()`, which might release the lock, is invoked by a sibling nested pattern.
  void releasingSibling(ReleasingFirst first, ReleasingLast last) {
    synchronized (staticLock) {
      // :: error: [lock.not.held]
      if (first instanceof ReleasingFirst(Releasing(int a), GuardSatisfiedReceiver(int i))) {}
    }
    synchronized (staticLock) {
      // The nested pattern for `g` invokes `i()` before the nested pattern for `r` invokes `a()`.
      if (last instanceof ReleasingLast(GuardSatisfiedReceiver(int i), Releasing(int a))) {}
    }
  }

  // The accessor `a()`, which might release the lock, is invoked by an earlier record pattern.
  void releasedByEarlierMatch(
      Releasing r,
      @GuardedBy("RecordPatternAccessorReceiver.staticLock") GuardSatisfiedReceiver g) {
    synchronized (staticLock) {
      if (g instanceof GuardSatisfiedReceiver(int i)) {}
      if (g instanceof GuardSatisfiedReceiver(int i)) {}
      if (r instanceof Releasing(int a)) {}
      // :: error: [lock.not.held]
      if (g instanceof GuardSatisfiedReceiver(int i)) {}
    }
  }

  // The lock might have been released by the previous iteration.
  void releasedByPreviousIteration(
      Releasing r,
      @GuardedBy("RecordPatternAccessorReceiver.staticLock") GuardSatisfiedReceiver g) {
    synchronized (staticLock) {
      for (int n = 0; n < 2; n++) {
        // :: error: [lock.not.held]
        if (g instanceof GuardSatisfiedReceiver(int i)) {}
        if (r instanceof Releasing(int a)) {}
      }
    }
  }

  void guardedSwitch(@GuardedBy("lock") Object o) {
    synchronized (lock) {
      switch (o) {
        case GuardSatisfiedReceiver(int i) -> {}
        default -> {}
      }
    }
    switch (o) {
      // :: error: [lock.not.held]
      case GuardSatisfiedReceiver(int i) -> {}
      default -> {}
    }
  }
}
