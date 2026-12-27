import org.checkerframework.checker.nullness.qual.Nullable;

// Arrays whose element types are a type variable and one of its bounds can be the same array.
public class ArrayAliasingIntersectionBound {

  static <T extends Number & Comparable<T>> void writeThroughTypeVariable(
      @Nullable T[] ts, @Nullable Comparable<T>[] cs, T t) {
    if (cs[0] != null) {
      ts[0] = null;
      // If `ts` and `cs` are the same array, the assignment to `ts[0]` sets `cs[0]` to null.
      // :: error: [dereference.of.nullable]
      cs[0].compareTo(t);
    }
  }

  static <T extends Number & Comparable<T>> void writeThroughBound(
      @Nullable T[] ts, @Nullable Comparable<T>[] cs, T t) {
    if (ts[0] != null) {
      cs[0] = null;
      // If `ts` and `cs` are the same array, the assignment to `cs[0]` sets `ts[0]` to null.
      // :: error: [dereference.of.nullable]
      ts[0].intValue();
    }
  }

  // `Thread[]` is a subtype of `Runnable[]`, but `ts` and `rs` cannot be the same array, because no
  // class is a subclass of both `Number` and `Thread`.
  static <T extends Number & Runnable> void classBoundUnrelatedToOtherClass(
      @Nullable T[] ts, @Nullable Thread[] rs) {
    if (rs[0] != null) {
      ts[0] = null;
      rs[0].run();
    }
  }

  static <T extends Number & Runnable> void interfaceBound(
      @Nullable T[] ts, @Nullable Runnable[] rs) {
    if (rs[0] != null) {
      ts[0] = null;
      // If `ts` and `rs` are the same array, the assignment to `ts[0]` sets `rs[0]` to null.
      // :: error: [dereference.of.nullable]
      rs[0].run();
    }
  }

  // `Integer` is final and does not implement `Runnable`, but `ts` and `is` can be the same array:
  // see `callFinalClassNotSatisfyingBound()`.
  static <T extends Number & Runnable> void finalClassNotSatisfyingBound(
      @Nullable T[] ts, @Nullable Integer[] is) {
    if (is[0] != null) {
      ts[0] = null;
      // If `ts` and `is` are the same array, the assignment to `ts[0]` sets `is[0]` to null.
      // :: error: [dereference.of.nullable]
      is[0].intValue();
    }
  }

  // The call to `pack()` creates an `Integer[]`, the erasure of `U[]`, which is both a `U[]` and an
  // `Integer[]`.
  static <U extends Integer & Runnable> void callFinalClassNotSatisfyingBound(U value) {
    @Nullable U[] a = pack(value);
    finalClassNotSatisfyingBound(a, a);
  }

  static <T extends Number & Comparable<T>> void finalClassSatisfyingBounds(
      @Nullable T[] ts, @Nullable Integer[] is) {
    if (is[0] != null) {
      ts[0] = null;
      // If `ts` and `is` are the same array, the assignment to `ts[0]` sets `is[0]` to null.
      // :: error: [dereference.of.nullable]
      is[0].intValue();
    }
  }

  @SafeVarargs
  static <U> U[] pack(U... values) {
    return values;
  }

  // The call to `pack()` creates an `Integer[]`, the erasure of `T[]`, so `a` and `b` are the same
  // array, even though `Integer` is final and does not implement `Runnable`.
  static <T extends Integer & Runnable> void genericArrayCreationOfErasure(T value) {
    @Nullable T[] a = pack(value);
    @Nullable Integer[] b = a;
    b[0] = 1;
    if (a[0] != null) {
      b[0] = null;
      // :: error: [dereference.of.nullable]
      a[0].intValue();
    }
  }

  // A varargs call creates an `Integer[]`, the erasure of `T[]`, so `xs` and `alias` can be the
  // same array.
  @SafeVarargs
  static <T extends Integer & Runnable> void varargsOfErasure(@Nullable T... xs) {
    @Nullable Integer[] alias = xs;
    alias[0] = 1;
    xs[0] = null;
    // :: error: [dereference.of.nullable]
    alias[0].intValue();
  }

  static void unrelatedArrays(@Nullable Integer[] is, @Nullable String[] ss) {
    if (is[0] != null) {
      ss[0] = null;
      is[0].intValue();
    }
  }
}
