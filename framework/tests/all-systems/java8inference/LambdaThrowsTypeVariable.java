// Test case for a lambda that calls a method whose `throws` clause is a type variable.  The
// exception that the lambda can throw is the type argument of the call, not the type variable.

import java.io.IOException;

public class LambdaThrowsTypeVariable {

  interface Thrower<E extends Exception> {
    void run() throws E;
  }

  static <E extends IOException> void call(Thrower<E> thrower) {}

  static <X extends Exception> void mightThrow(Class<X> c) throws X {}

  // The type argument of `mightThrow` is an unchecked exception, so the lambda implies no lower
  // bound on `E`.
  static void uncheckedTypeArgument() {
    call(() -> mightThrow(RuntimeException.class));
  }
}
