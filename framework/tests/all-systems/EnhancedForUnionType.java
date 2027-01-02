// The element type of the iterable of an enhanced `for` loop can be a union type, which
// javac infers from the type of a multi-catch parameter.

import java.util.List;

@SuppressWarnings({
  "ainfertest", // only check WPI for crashes
  "confidential" // true positive: thrown exception might be @UnknownConfidential
})
public class EnhancedForUnionType {

  static class E1 extends Exception {}

  static class E2 extends Exception {}

  void thrower() throws E1, E2 {}

  void unionElement() {
    try {
      thrower();
    } catch (E1 | E2 e) {
      for (Exception x : List.of(e)) {
        x.toString();
      }
    }
  }

  @SafeVarargs
  static <T> T[] toArray(T... elements) {
    return elements;
  }

  void unionArrayComponent() {
    try {
      thrower();
    } catch (E1 | E2 e) {
      for (Exception x : toArray(e)) {
        x.toString();
      }
    }
  }

  void unionInNestedTypeArgument() {
    try {
      thrower();
    } catch (E1 | E2 e) {
      for (List<? extends Exception> l : List.of(List.of(e))) {
        for (Exception x : l) {
          x.toString();
        }
      }
    }
  }
}
