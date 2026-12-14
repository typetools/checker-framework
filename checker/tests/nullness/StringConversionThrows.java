import org.checkerframework.checker.nullness.qual.Nullable;

// The string conversion of an operand of reference type invokes its toString() method, which might
// throw an exception.
public class StringConversionThrows {

  void concatenation(Object o) {
    @Nullable Object x = "";
    try {
      x = null;
      String s = "" + o;
      x = "";
    } catch (RuntimeException e) {
      // The catch clause is reachable from the string conversion, where x is null.
      // :: error: (dereference.of.nullable)
      x.toString();
    }
  }

  void compoundAssignment(Object o) {
    @Nullable Object x = "";
    String s = "";
    try {
      x = null;
      s += o;
      x = "";
    } catch (RuntimeException e) {
      // :: error: (dereference.of.nullable)
      x.toString();
    }
  }

  // The string conversion of the left-hand side of a compound assignment.
  void compoundAssignmentObjectTarget(Object o) {
    @Nullable Object x = "";
    try {
      x = null;
      o += "x";
      x = "";
    } catch (RuntimeException e) {
      // :: error: (dereference.of.nullable)
      x.toString();
    }
  }

  // The string conversion of a primitive or boxed value does not throw.
  void primitiveAndBoxed(int i, Integer boxed) {
    @Nullable Object x = "";
    try {
      x = null;
      String s = "" + i + boxed;
      x = "";
    } catch (RuntimeException e) {
      x.toString();
    }
  }
}
