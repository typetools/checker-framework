// Test case for type argument inference of a generic method call that is a dimension expression of
// an array creation expression.  The component type of the array is not the target type of a
// dimension expression.

import org.checkerframework.checker.nullness.qual.Nullable;

public class InferenceInArrayDimension {

  static <T> T id(T t) {
    return t;
  }

  static void dimension() {
    Object array = new @Nullable String[id(5)];
  }

  static void nestedCall() {
    Object array = new @Nullable String[id(id(5))];
  }

  static void conditional(boolean b) {
    Object array = new @Nullable String[(b ? id(5) : 6)];
  }

  // The component type of the outer array creation is the target type of each initializer, but not
  // of the dimension expression within the initializer.
  static void dimensionWithinInitializer() {
    Object array = new @Nullable String[][] {new @Nullable String[id(5)]};
  }
}
