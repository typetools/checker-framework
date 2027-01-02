// An enhanced `for` loop over a multi-catch parameter, whose type is a union type, calls the
// `iterator()` method of the least upper bound of the alternatives.

@SuppressWarnings("serial")
public abstract class EnhancedForMultiCatch {
  abstract static class Base extends Exception implements Iterable<String> {}

  abstract static class A extends Base {}

  abstract static class B extends Base {}

  abstract void mayThrow() throws A, B;

  void loop() {
    try {
      mayThrow();
    } catch (A | B e) {
      for (String s : e) {}
    }
  }
}
