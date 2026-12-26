// Test case for a lambda whose function type throws an inference variable, but whose body throws no
// checked exception.  JLS 18.2.5 implies a `throws` bound on the inference variable, so inference
// resolves the variable to RuntimeException, not to Exception.

public class LambdaThrowsNoCheckedException {

  interface Thrower<E extends Exception> {
    void run() throws E;
  }

  interface Wrapper<E extends Exception> {
    E get();
  }

  // This method does not have a `throws E` clause, so only the lambda can imply a `throws` bound.
  static <E extends Exception> Wrapper<E> wrap(Thrower<E> thrower) {
    throw new AssertionError();
  }

  static void noCheckedException() {
    RuntimeException e = wrap(() -> {}).get();
  }
}
