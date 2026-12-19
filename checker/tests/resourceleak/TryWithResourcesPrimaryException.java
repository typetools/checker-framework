// Tests that the Resource Leak Checker does not ignore the exception that propagates from a
// try-with-resources statement after the statement closes its resource and suppresses any
// exception that close() throws.  The exception is an IOException, which the Resource Leak Checker
// does not ignore.

import java.io.*;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethodsOnException;
import org.checkerframework.checker.mustcall.qual.*;
import org.checkerframework.dataflow.qual.TerminatesExecution;

abstract class TryWithResourcesPrimaryException {

  public abstract @Owning Closeable alloc() throws IOException;

  public abstract @Owning Closeable allocWithoutException();

  public abstract void mightThrow() throws IOException;

  void leakWhenTryBlockThrows() throws IOException {
    // :: error: [required.method.not.called]
    Closeable c = alloc();
    try (Closeable r = allocWithoutException()) {
      // If mightThrow() throws, c is not closed.
      mightThrow();
      c.close();
    }
  }

  void closedInTryBlock() throws IOException {
    Closeable c = alloc();
    try (Closeable r = allocWithoutException()) {
      c.close();
      mightThrow();
    }
  }

  // A resource whose close() terminates execution by throwing an Error, which the Resource Leak
  // Checker ignores.  The try-with-resources statement suppresses that Error and rethrows the
  // primary exception.
  static class TerminatingClose implements Closeable {
    @Override
    @TerminatesExecution
    public void close() {
      throw new Error();
    }
  }

  void leakWhenTryBlockThrowsAndCloseTerminates() throws IOException {
    // :: error: [required.method.not.called]
    Closeable c = alloc();
    try (TerminatingClose r = new TerminatingClose()) {
      // If mightThrow() throws, c is not closed.
      mightThrow();
      c.close();
    }
  }

  // A resource whose close() promises to call finish() if close() throws an Exception, but which
  // terminates execution by throwing an Error without calling finish().
  @InheritableMustCall({"close", "finish"})
  @SuppressWarnings(
      "declaration.inconsistent.with.implements.clause") // stronger @InheritableMustCall
  abstract static class FinishingTerminatingClose implements Closeable {
    abstract void finish();

    @Override
    @TerminatesExecution
    @EnsuresCalledMethodsOnException(value = "this", methods = "finish")
    public abstract void close();
  }

  abstract @Owning FinishingTerminatingClose allocFinishing();

  void finishNotCalledWhenTryBlockThrowsAndCloseTerminates() throws IOException {
    // If mightThrow() throws an IOException, then close() throws an Error without calling
    // finish(), and the try-with-resources statement rethrows the IOException.
    // :: error: [required.method.not.called]
    try (FinishingTerminatingClose r = allocFinishing()) {
      mightThrow();
      r.finish();
    }
  }

  // A resource whose close() calls finish(), whether close() returns normally or throws an
  // Exception.
  @InheritableMustCall({"close", "finish"})
  @SuppressWarnings(
      "declaration.inconsistent.with.implements.clause") // stronger @InheritableMustCall
  abstract static class FinishingClose implements Closeable {
    abstract void finish();

    @Override
    @EnsuresCalledMethods(value = "this", methods = "finish")
    @EnsuresCalledMethodsOnException(value = "this", methods = "finish")
    public abstract void close();
  }

  abstract @Owning FinishingClose allocFinishingClose();

  // If mightThrow() throws an IOException, then the statement rethrows it after close() either
  // returns normally or throws an exception.  close() calls finish() unless it throws an Error,
  // which the Resource Leak Checker ignores.
  void finishCalledWhenTryBlockThrows() throws IOException {
    try (FinishingClose r = allocFinishingClose()) {
      mightThrow();
    }
  }

  // A resource whose close() calls finish() if close() returns normally.
  @InheritableMustCall({"close", "finish"})
  @SuppressWarnings(
      "declaration.inconsistent.with.implements.clause") // stronger @InheritableMustCall
  abstract static class FinishingNormallyClose implements Closeable {
    abstract void finish();

    @Override
    @EnsuresCalledMethods(value = "this", methods = "finish")
    public abstract void close();
  }

  abstract @Owning FinishingNormallyClose allocFinishingNormallyClose();

  // If mightThrow() throws an IOException, then the statement rethrows it after close() either
  // returns normally, having called finish(), or throws an unchecked exception, which the Resource
  // Leak Checker ignores.
  void finishCalledByNormalCloseWhenTryBlockThrows() throws IOException {
    try (FinishingNormallyClose r = allocFinishingNormallyClose()) {
      mightThrow();
    }
  }

  // The statement calls addSuppressed() on the IOException that mightThrow() throws, if r.close()
  // throws an exception.  That call throws an IllegalArgumentException only if r.close() throws
  // the IOException itself, which the Resource Leak Checker treats as infeasible.
  void closedInHandlerAroundTryWithResources() throws IOException {
    Closeable c = allocWithoutException();
    try {
      try (Closeable r = allocWithoutException()) {
        mightThrow();
      }
    } catch (IOException e) {
      c.close();
      throw e;
    }
    c.close();
  }

  // Like closedInHandlerAroundTryWithResources, but a handler for RuntimeException encloses the
  // statement.  The addSuppressed() call's IllegalArgumentException edge leads to that handler,
  // with a store in which c is not closed.  The Resource Leak Checker ignores that edge, so the
  // store of the handler reflects only the IllegalStateException path, on which c is closed.
  void closedBeforeRuntimeExceptionHandler(boolean b) throws IOException {
    Closeable c = allocWithoutException();
    try {
      try {
        try (Closeable r = allocWithoutException()) {
          mightThrow();
        }
      } catch (IOException e) {
        c.close();
        throw e;
      }
      c.close();
      if (b) {
        throw new IllegalStateException();
      }
    } catch (RuntimeException e) {
    }
  }

  static class CloseException extends Exception {}

  interface ResourceWithCloseException extends AutoCloseable {
    @Override
    void close() throws CloseException;
  }

  public abstract @Owning ResourceWithCloseException allocWithCloseException();

  public abstract void alwaysThrows() throws IOException;

  // The try block always throws an IOException.  If close() throws a CloseException, the statement
  // suppresses it and rethrows the IOException, so the CloseException handler is unreachable.  The
  // IOException handler closes c.  If the CloseException replaced the IOException, then c would
  // leak on the path through the CloseException handler.
  void primaryExceptionNotReplaced() throws IOException {
    Closeable c = allocWithoutException();
    try {
      try (ResourceWithCloseException r = allocWithCloseException()) {
        alwaysThrows();
        throw new Error();
      }
    } catch (IOException e) {
      c.close();
    } catch (CloseException e) {
      // unreachable
    }
  }
}
