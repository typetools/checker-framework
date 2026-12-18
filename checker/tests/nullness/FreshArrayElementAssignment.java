import org.checkerframework.checker.nullness.qual.Nullable;

// Each evaluation of an array creation expression creates a different array, so an assignment to an
// element of one fresh array says nothing about the element of another fresh array.
public class FreshArrayElementAssignment {

  void elementOfFreshArray() {
    (new @Nullable Object[1])[0] = "";
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[1])[0].toString();
  }

  void elementOfElementOfFreshArray() {
    (new @Nullable Object[][] {new @Nullable Object[1]})[0][0] = "";
    // :: error: (dereference.of.nullable)
    (new @Nullable Object[][] {new @Nullable Object[1]})[0][0].toString();
  }
}
