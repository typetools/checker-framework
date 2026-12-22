// Test case for type argument inference of a generic method call that is a dimension expression of
// an array creation expression.  The component type of the array is not the target type of a
// dimension expression.

public class InferenceInArrayDimension {

  static <T> T id(T t) {
    return t;
  }

  static void dimension() {
    Object array = new String[id(5)];
  }
}
