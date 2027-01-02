// @below-java21-jdk-skip-test

// None of the WPI formats supports the new Java 21 language features, so skip inference until they
// do.
// @infer-jaifs-skip-test
// @infer-ajava-skip-test
// @infer-stubs-skip-test

// Test case for type argument inference of a generic method call that is the guard of a case, when
// the case is within a switch expression that is an argument of another generic method call.  The
// guard is not a result expression of the switch expression, so the guard has no part in the
// inference of the outer call.

public class InferenceInSwitchGuard {

  static <T> void consume(T t) {}

  static <T> T id(T t) {
    return t;
  }

  static void guard(Object o, Boolean flag, String a, String b) {
    consume(
        switch (o) {
          case String s when id(flag) -> a;
          default -> b;
        });
  }

  static void parenthesizedGuard(Object o, Boolean flag, String a, String b) {
    consume(
        switch (o) {
          case String s when (id(flag)) -> id(a);
          default -> b;
        });
  }

  // The guard is in a switch statement that is within a switch expression.
  static void guardInSwitchStatement(Object o, Boolean flag, String a, String b) {
    consume(
        switch (o) {
          case String s -> {
            switch (o) {
              case Integer i when id(flag) -> {}
              default -> {}
            }
            yield a;
          }
          default -> b;
        });
  }
}
