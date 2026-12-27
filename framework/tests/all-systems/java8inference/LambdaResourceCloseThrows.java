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

  static class OtherException extends Exception {}

  static class Resource<E extends Exception> implements AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    public void close() throws E {}
  }

  // The resource is an expression rather than a variable declaration.
  static void closeOfVariableThrows(Closeable c) {
    IOException e =
        wrap(
                () -> {
                  try (c) {
                    return "";
                  }
                })
            .get();
  }

  // The type of the resource determines which exception `close()` throws.
  static void closeThrowsTypeArgument(Resource<IOException> r) {
    IOException e =
        wrap(
                () -> {
                  try (r) {
                    return "";
                  }
                })
            .get();
  }

  static <R extends Resource<IOException>> void closeOfTypeVariableThrows(R r) {
    IOException e =
        wrap(
                () -> {
                  try (r) {
                    return "";
                  }
                })
            .get();
  }

  // The `catch` clause catches the exception that `close()` throws.
  static void closeExceptionIsCaught(Resource<IOException> r) {
    OtherException e =
        wrap(
                () -> {
                  try (r) {
                    throw new OtherException();
                  } catch (IOException ex) {
                    return "";
                  }
                })
            .get();
  }

  // The `finally` block cannot complete normally, so it discards the exception that `close()`
  // throws.
  static void closeExceptionIsDiscarded(Closeable r, boolean flag) {
    OtherException e =
        wrap(
                () -> {
                  if (flag) {
                    try (r) {
                    } finally {
                      return "";
                    }
                  }
                  throw new OtherException();
                })
            .get();
  }

  // The `finally` block can complete normally, so the exception that `close()` throws escapes.
  static void closeThrowsDespiteFinally(Closeable r) {
    IOException e =
        wrap(
                () -> {
                  try (r) {
                    return "";
                  } finally {
                    open();
                  }
                })
            .get();
  }

  interface ThrowsIO extends AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    void close() throws IOException;
  }

  interface ThrowsOther extends AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    void close() throws OtherException;
  }

  interface ThrowsIOAndOther extends AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    void close() throws IOException, OtherException;
  }

  interface ThrowsTypeArgument<E extends Exception> extends AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    void close() throws E;
  }

  interface Neither extends ThrowsIO, ThrowsOther {}

  interface OnlyOther extends ThrowsIOAndOther, ThrowsTypeArgument<OtherException> {}

  static class ThirdException extends Exception {}

  // No checked exception is permitted by both of the inherited declarations of `close()`.
  static void closeOfMultipleInterfaces(Neither r) {
    ThirdException e =
        wrap(
                () -> {
                  try (r) {
                    throw new ThirdException();
                  }
                })
            .get();
  }

  static <R extends ThrowsIO & ThrowsOther> void closeOfIntersection(R r) {
    ThirdException e =
        wrap(
                () -> {
                  try (r) {
                    throw new ThirdException();
                  }
                })
            .get();
  }

  // Both of the inherited declarations of `close()` permit `OtherException`.
  static void closeThrowsCommonException(OnlyOther r) {
    OtherException e =
        wrap(
                () -> {
                  try (r) {
                    return "";
                  }
                })
            .get();
  }
}
