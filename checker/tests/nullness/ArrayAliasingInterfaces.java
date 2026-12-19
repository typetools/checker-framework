import org.checkerframework.checker.nullness.qual.Nullable;

// Arrays whose element types are unrelated interfaces, or a class and an unrelated interface, can
// be the same array, because one object can implement both types.
public class ArrayAliasingInterfaces {

  interface I {}

  interface J {}

  static class C {}

  static final class FinalC {}

  static void twoInterfaces(@Nullable I[] is, @Nullable J[] js) {
    if (js[0] != null) {
      is[0] = null;
      // If `is` and `js` are the same array, the assignment to `is[0]` sets `js[0]` to null.
      // :: error: [dereference.of.nullable]
      js[0].toString();
    }
  }

  static void classAndInterface(@Nullable C[] cs, @Nullable Runnable[] rs) {
    if (cs[0] != null) {
      rs[0] = null;
      // If `cs` and `rs` are the same array, the assignment to `rs[0]` sets `cs[0]` to null.
      // :: error: [dereference.of.nullable]
      cs[0].toString();
    }
  }

  // No object is both a `FinalC` and an `I`, but the checker conservatively treats an array whose
  // component type is an interface as possibly being the same array as any array of references.
  static void finalClassAndInterface(@Nullable FinalC[] fs, @Nullable I[] is) {
    if (fs[0] != null) {
      is[0] = null;
      // If `fs` and `is` are the same array, the assignment to `is[0]` sets `fs[0]` to null.
      // :: error: [dereference.of.nullable]
      fs[0].toString();
    }
  }

  static class Holder<X> {
    X[] arr;

    Holder(X[] arr) {
      this.arr = arr;
    }
  }

  // The type of `hp.arr` is `CAP#1[]`, where the capture variable `CAP#1` has the upper bound
  // `I[]`, so the erasure of its component type is an array.  (A declared type variable cannot
  // have an array type as its bound, but a capture variable can.)  `hp.arr` and `q` can be the
  // same array, such as a `D[][]` where class `D` implements `I` and `J`.
  static void captureWithInterfaceArrayBound(
      Holder<? extends I @Nullable []> hp, J[] @Nullable [] q) {
    if (hp.arr[0] != null) {
      q[0] = null;
      // If `hp.arr` and `q` are the same array, the assignment to `q[0]` sets `hp.arr[0]` to null.
      // :: error: [dereference.of.nullable]
      hp.arr[0].toString();
    }
  }
}
