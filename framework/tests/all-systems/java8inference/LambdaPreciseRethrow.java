// Test case for a lambda that rethrows an effectively final exception parameter.  By JLS 11.2.2,
// such a `throw` statement can throw only the exceptions that the `try` block can throw, not every
// exception of the declared type of the exception parameter.

import java.io.IOException;

public class LambdaPreciseRethrow {

  interface ThrowingSupplier<T, E extends Exception> {
    T get() throws E;
  }

  static <T, E extends IOException> T call(ThrowingSupplier<T, E> supplier) throws E {
    return supplier.get();
  }

  static String mightThrow() throws IOException {
    return "";
  }

  static void rethrow() throws IOException {
    call(() -> {
      try {
        return mightThrow();
      } catch (Exception e) {
        throw e;
      }
    });
  }
}
