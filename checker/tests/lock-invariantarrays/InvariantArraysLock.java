import org.checkerframework.checker.lock.qual.GuardedBy;
import org.checkerframework.checker.lock.qual.LockHeld;
import org.checkerframework.checker.lock.qual.LockPossiblyHeld;

// The Lock Checker has two qualifier hierarchies:  that of @GuardedBy and that of @LockHeld.
public class InvariantArraysLock {
  static <T> T first(@GuardedBy({}) T[] a) {
    throw new RuntimeException();
  }

  static <T> T firstPlain(T[] a) {
    throw new RuntimeException();
  }

  static <T> @GuardedBy({}) T[] arrOf(T t) {
    throw new RuntimeException();
  }

  static <T> T[] arrOfPlain(T t) {
    throw new RuntimeException();
  }

  // T's lower bound is @LockPossiblyHeld, so no T is valid in the calls to `first` and
  // `firstPlain`.
  void test(@LockHeld Object[] held, @LockHeld Object o) {
    // The use of T in the type of `a` has a primary annotation, so inference adds no qualifier
    // bound
    // to T.  Inference succeeds, and the type-checker reports the mismatch.
    // :: error: (argument)
    @LockPossiblyHeld Object x = first(held);
    // :: error: (type.arguments.not.inferred)
    @LockPossiblyHeld Object y = firstPlain(held);
    @LockPossiblyHeld Object[] a = arrOf(o);
    @LockPossiblyHeld Object[] b = arrOfPlain(o);
  }
}
