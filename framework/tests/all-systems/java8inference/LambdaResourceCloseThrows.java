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

    void set(E e);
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

  interface ThrowsTypeArgument2<E extends Exception> extends AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    void close() throws E;
  }

  interface Both<E extends Exception> extends ThrowsTypeArgument<E>, ThrowsTypeArgument2<E> {}

  // Both of the inherited declarations of `close()` throw the same type argument.
  static void closeThrowsSameTypeArgument(Both<IOException> r) {
    IOException e =
        wrap(
                () -> {
                  try (r) {
                    return "";
                  }
                })
            .get();
  }

  interface NotAutoCloseable {
    void close() throws IOException;
  }

  interface ThrowsTypeArgumentAndIO<E extends Exception>
      extends ThrowsTypeArgument<E>, ThrowsTypeArgument2<E>, NotAutoCloseable {}

  // Two of the inherited declarations of `close()` throw the same captured type variable. All three
  // declarations permit `IOException`. Without the declaration in `NotAutoCloseable`, javac would
  // reject the `try` statement, because javac does not capture the type of a resource.
  static void closeThrowsWildcard(ThrowsTypeArgumentAndIO<? super IOException> r) {
    IOException e =
        wrap(
                () -> {
                  try (r) {
                    return "";
                  }
                })
            .get();
  }

  // Before JDK 26, javac ignores a warning suppression that is on `close()` itself.
  @SuppressWarnings("unchecked") // The throws clause of `close()` requires unchecked conversion.
  interface UncheckedOverride<E extends Exception> extends ThrowsTypeArgument<E> {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    void close() throws Exception;
  }

  // The throws clause of the overridden declaration of `close()` is irrelevant.
  static void closeThrowsMoreThanOverridden(UncheckedOverride<IOException> r) {
    // This call is legal only if `E` is inferred to be `Exception` rather than `IOException`.
    wrap(
            () -> {
              try (r) {
                return "";
              }
            })
        .set(new Exception());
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

  interface ThrowsException extends AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    void close() throws Exception;
  }

  // For a resource whose type is an intersection type, javac behaves as if it called `close()` on
  // each bound.
  static void closeOfIntersectionCast(ThrowsException r) {
    var both = (ThrowsException & ThrowsIO) r;
    // This call is legal only if `E` is inferred to be `Exception` rather than `IOException`.
    wrap(
            () -> {
              try (both) {
                return "";
              }
            })
        .set(new Exception());
  }

  interface ThrowsExceptionNotAutoCloseable {
    void close() throws Exception;
  }

  // javac disregards a bound that is not an AutoCloseable.
  static void closeOfIntersectionCastNotAutoCloseable(ThrowsIO r) {
    IOException e =
        wrap(
                () -> {
                  try (var both = (ThrowsExceptionNotAutoCloseable & ThrowsIO) r) {
                    return "";
                  }
                })
            .get();
  }
}
