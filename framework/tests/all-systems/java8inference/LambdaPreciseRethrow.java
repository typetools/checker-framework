// Test case for a lambda that rethrows an effectively final exception parameter.  By JLS 11.2.2,
// such a `throw` statement can throw only the exceptions that the `try` block can throw, not every
// exception of the declared type of the exception parameter.
//
// In each method that calls `call`, the upper bound of the inference variable E is IOException.
// Attributing to the lambda an exception that is not a subtype of IOException gives E an
// inconsistent lower bound, which is reported as a "type.argument.inference.crashed" error.

import java.io.Closeable;
import java.io.FileNotFoundException;
import java.io.IOException;

public class LambdaPreciseRethrow {

  interface ThrowingSupplier<T, E extends Exception> {
    T get() throws E;
  }

  static <T, E extends IOException> T call(ThrowingSupplier<T, E> supplier) throws E {
    return supplier.get();
  }

  static <T, E extends Exception> T callAny(ThrowingSupplier<T, E> supplier) throws E {
    return supplier.get();
  }

  /**
   * Makes a too-narrow inferred exception type observable: a lambda that is passed to {@link
   * #callBounded} can throw only subtypes of E.
   */
  static class Bounded<E extends Exception> {
    <T, F extends E> T callBounded(ThrowingSupplier<T, F> supplier) throws F {
      return supplier.get();
    }
  }

  /** Returns a Bounded whose type argument is inferred from the exceptions the lambda can throw. */
  static <T, E extends Exception> Bounded<E> boundedBy(ThrowingSupplier<T, E> supplier) {
    return new Bounded<E>();
  }

  static class Resource implements AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    public void close() throws IOException {}
  }

  static class GenericResource<X extends Exception> implements AutoCloseable {
    @Override
    @SuppressWarnings("lock:override.receiver") // True positive.
    public void close() throws X {}
  }

  static String mightThrow() throws IOException {
    return "";
  }

  static String mightThrowFileNotFound() throws FileNotFoundException {
    return "";
  }

  static String mightThrowException() throws Exception {
    return "";
  }

  static String mightThrowCloneNotSupported() throws CloneNotSupportedException {
    return "";
  }

  static <X extends Exception> void mightThrowArgument(X exception) throws X {}

  static Closeable open() throws IOException {
    throw new IOException();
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

  static void rethrowParenthesized() throws IOException {
    call(() -> {
      try {
        return mightThrow();
      } catch (Exception e) {
        throw (e);
      }
    });
  }

  /** An earlier catch clause catches one of the exceptions that the `try` block can throw. */
  static void rethrowAfterEarlierCatch() throws IOException {
    call(() -> {
      try {
        mightThrowCloneNotSupported();
        return mightThrow();
      } catch (CloneNotSupportedException e) {
        return "";
      } catch (Exception e) {
        throw e;
      }
    });
  }

  /** The type of the exception parameter is narrower than the exception that `try` can throw. */
  static void rethrowNarrower() throws IOException {
    call(() -> {
      try {
        return mightThrowException();
      } catch (FileNotFoundException e) {
        return "";
      } catch (IOException e) {
        throw e;
      } catch (Exception e) {
        return "";
      }
    });
  }

  static void rethrowMultiCatch() throws IOException {
    call(() -> {
      try {
        return mightThrow();
      } catch (RuntimeException | IOException e) {
        throw e;
      }
    });
  }

  static void rethrowMultiCatchChecked() throws Exception {
    callAny(() -> {
      try {
        mightThrowCloneNotSupported();
        return mightThrow();
      } catch (CloneNotSupportedException | IOException e) {
        throw e;
      }
    });
  }

  static void rethrowTwice() throws IOException {
    call(() -> {
      try {
        try {
          return mightThrow();
        } catch (Exception inner) {
          throw inner;
        }
      } catch (Exception outer) {
        throw outer;
      }
    });
  }

  /** The type of the thrown exception is the type argument of the invocation. */
  static void rethrowTypeArgument() throws IOException {
    call(() -> {
      try {
        mightThrowArgument(new IOException());
        return "";
      } catch (Exception e) {
        throw e;
      }
    });
  }

  /** The `try` block can throw no checked exception, so neither can the lambda. */
  static void rethrowUnchecked() throws IOException {
    call(() -> {
      try {
        return "";
      } catch (Exception e) {
        throw e;
      }
    });
  }

  /** The type variable in the throws clause of `mightThrowArgument` might be an IOException. */
  static void rethrowNarrowerTypeArgument() throws IOException {
    call(() -> {
      try {
        mightThrowArgument(new Exception());
        return "";
      } catch (IOException e) {
        throw e;
      } catch (Exception e) {
        return "";
      }
    });
  }

  /** The exception parameter is not effectively final, so `throw e` can throw any Exception. */
  static void rethrowReassigned() throws Exception {
    callAny(() -> {
      try {
        return mightThrow();
      } catch (Exception e) {
        e = new Exception();
        throw e;
      }
    });
  }

  /**
   * Like {@link #rethrowReassigned}, but inference crashes if the lambda is inferred to throw only
   * IOException.
   */
  static void rethrowReassignedNotNarrowed(boolean b) throws Exception {
    boundedBy(
            () -> {
              try {
                return mightThrow();
              } catch (Exception e) {
                e = new Exception();
                throw e;
              }
            })
        .callBounded(() -> {
          if (b) {
            throw new Exception();
          }
          return "";
        });
  }

  /** The inner and outer catch clauses each catch the type argument of `mightThrowArgument`. */
  static void rethrowTypeArgumentToEnclosingCatch() throws IOException {
    call(() -> {
      try {
        try {
          mightThrowArgument(new CloneNotSupportedException());
          return mightThrow();
        } catch (CloneNotSupportedException inner) {
          throw inner;
        }
      } catch (CloneNotSupportedException outer) {
        return "";
      }
    });
  }

  /** The `try` block and the implicit call to `close()` can throw only IOException. */
  static void rethrowWithIOExceptionResource() throws IOException {
    call(() -> {
      try (Closeable c = open()) {
        return mightThrow();
      } catch (Exception e) {
        throw e;
      }
    });
  }

  /** The exception that `close()` can throw is a type argument of the type of the resource. */
  static void rethrowWithGenericResource() throws IOException {
    call(() -> {
      try (GenericResource<IOException> r = new GenericResource<IOException>()) {
        return "";
      } catch (Exception e) {
        throw e;
      }
    });
  }

  /** Inference crashes if the IOException that `close()` can throw is omitted. */
  static void rethrowCloseException() throws IOException {
    boundedBy(
            () -> {
              try (Resource r = new Resource()) {
                return mightThrowFileNotFound();
              } catch (Exception e) {
                throw e;
              }
            })
        .callBounded(() -> mightThrow());
  }

  /** Like {@link #rethrowCloseException}, but no catch clause catches the exception. */
  static void uncaughtCloseException() throws IOException {
    boundedBy(
            () -> {
              try (Resource r = new Resource()) {
                return mightThrowFileNotFound();
              }
            })
        .callBounded(() -> mightThrow());
  }

  static void rethrowWithResource() throws Exception {
    callAny(() -> {
      try (Closeable c = open()) {
        return mightThrowCloneNotSupported();
      } catch (Exception e) {
        throw e;
      }
    });
  }

  static void rethrowMultiCatchWithResource() throws Exception {
    callAny(() -> {
      try {
        try (Closeable c = open()) {
          return mightThrowCloneNotSupported();
        } catch (CloneNotSupportedException | IOException inner) {
          throw inner;
        }
      } catch (Exception outer) {
        throw outer;
      }
    });
  }
}
