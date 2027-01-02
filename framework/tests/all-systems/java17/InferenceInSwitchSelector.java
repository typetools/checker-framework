// @below-java17-jdk-skip-test

// Test case for type argument inference of a generic method call that is the selector of a switch
// expression, when the switch expression is an argument of another generic method call.  The
// selector is not a result expression of the switch expression, so the selector has no part in the
// inference of the outer call.

public class InferenceInSwitchSelector {

  static <T> void consume(T t) {}

  static <T> T id(T t) {
    return t;
  }

  static void selector(Integer i, String a, String b) {
    consume(
        switch (id(i)) {
          case 1 -> a;
          default -> b;
        });
  }

  static void genericResult(Integer i, String a, String b) {
    consume(
        switch (id(i)) {
          case 1:
            yield id(a);
          default:
            yield b;
        });
  }
}
