import org.checkerframework.checker.nullness.qual.Nullable;

// An expression whose type is a type variable can evaluate to an object of a final class that does
// not implement an interface bound of the type variable, because a generic array creation creates
// an array of the erasure.
public class FieldAliasingThroughGenericArray {

  static class Holder {
    @Nullable Object g;
  }

  static class Base {
    Holder f = new Holder();
  }

  static final class FinalBox extends Base {}

  // `FinalBox` is final and does not implement `Runnable`, but `a` and `b` can be the same array:
  // see `callFieldThroughArray()`.  Then `a[0]` and `b[0]` can be the same object, and assigning
  // `a[0].f` can change `b[0].f.g`.
  static <T extends Base & Runnable> void fieldThroughArray(T[] a, FinalBox[] b) {
    if (b[0].f.g != null) {
      a[0].f = new Holder();
      // :: error: [dereference.of.nullable]
      b[0].f.g.toString();
    }
  }

  @SafeVarargs
  static <U> U[] pack(U... values) {
    return values;
  }

  // The call to `pack()` creates a `FinalBox[]`, the erasure of `U[]`, which is both a `U[]` and a
  // `FinalBox[]`.  Its element can be any `FinalBox`.
  static <U extends FinalBox & Runnable> void callFieldThroughArray(U value) {
    U[] a = pack(value);
    FinalBox[] b = a;
    b[0] = new FinalBox();
    b[0].f.g = "non-null";
    fieldThroughArray(a, b);
  }
}
