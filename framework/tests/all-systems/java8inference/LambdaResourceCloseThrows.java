// Test case for a lambda whose only checked exception comes from the implicit call to `close()` in
// a try-with-resources statement (JLS 11.2.2).

import java.io.Closeable;
import java.io.IOException;

public class LambdaResourceCloseThrows {

  interface ThrowingSupplier<T, E extends Exception> {
    T get() throws E;
  }

  interface Wrapper<E extends Exception> {
    E get();
  }

  static <T, E extends Exception> Wrapper<E> wrap(ThrowingSupplier<T, E> supplier) {
    throw new AssertionError();
  }

  // This method declares no checked exception.
  static Closeable open() {
    throw new AssertionError();
  }

  static void closeThrows() {
    IOException e =
        wrap(
                () -> {
                  try (Closeable c = open()) {
                    return "";
                  }
                })
            .get();
  }
}
