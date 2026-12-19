import java.io.Serializable;
import org.checkerframework.checker.nullness.qual.Nullable;

// An array of a class and an array of an interface that the class does not implement can be the
// same array, if a subclass implements the interface.
public class ArrayAliasingInterfaceComponent {

  static class C {
    @Nullable Object f;
  }

  static class D extends C implements Serializable {}

  // A `D[]` is both a `C[]` and a `Serializable[]`, so `a` and `b` can be the same array, and
  // assigning `b[0]` can change `a[0].f`.
  static void fieldThroughArray(C[] a, Serializable[] b, D replacement) {
    if (a[0].f != null) {
      b[0] = replacement;
      // :: error: [dereference.of.nullable]
      a[0].f.toString();
    }
  }

  static void elementOfArray(@Nullable C[] a, @Nullable Serializable[] b) {
    if (a[0] != null) {
      b[0] = null;
      // :: error: [dereference.of.nullable]
      a[0].toString();
    }
  }

  static void callFieldThroughArray() {
    D[] ds = {new D()};
    ds[0].f = "non-null";
    D replacement = new D();
    fieldThroughArray(ds, ds, replacement);
  }
}
