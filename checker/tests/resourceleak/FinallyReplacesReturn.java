// Tests for cases where a `return` statement in a finally block replaces the value that a
// `return` statement in the try block returns.  The value of the first `return` statement never
// reaches the caller, so the method must fulfill its obligation.

import java.io.*;
import org.checkerframework.checker.mustcall.qual.*;

abstract class FinallyReplacesReturn {

  public abstract boolean choice();

  // alloc() throws no checked exception, so that a leak in these tests is not due to an exception
  // that alloc() throws in a finally block.
  public abstract @Owning Closeable alloc();

  public @Owning Closeable replacedAlways() {
    try {
      // :: error: [required.method.not.called]
      return alloc();
    } finally {
      return alloc();
    }
  }

  public @Owning Closeable replacedConditionally() {
    try {
      // :: error: [required.method.not.called]
      return alloc();
    } finally {
      if (choice()) {
        return alloc();
      }
    }
  }

  // :: error: [required.method.not.called]
  public @Owning Closeable replacedOwningParameter(@Owning Closeable r1) {
    try {
      return r1;
    } finally {
      return alloc();
    }
  }

  public @Owning Closeable replacedLocal() {
    // :: error: [required.method.not.called]
    Closeable r1 = alloc();
    try {
      return r1;
    } finally {
      return alloc();
    }
  }

  public @Owning Closeable replacedByBreak() {
    while (choice()) {
      try {
        // :: error: [required.method.not.called]
        return alloc();
      } finally {
        break;
      }
    }
    return alloc();
  }

  // OK: the break statement exits only a loop within the finally block, so the finally block
  // completes normally.
  public @Owning Closeable breakWithinFinally(@Owning Closeable r1) {
    try {
      return r1;
    } finally {
      while (choice()) {
        break;
      }
    }
  }

  // This is a false positive: each path returns r1.  Because the finally block can replace the
  // value of the try block's return statement, the try block's return statement does not transfer
  // the obligation of r1.  When choice() is false, the finally block completes normally and the
  // method returns r1, but the Resource Leak Checker does not transfer the obligation of r1.
  // :: error: [required.method.not.called]
  public @Owning Closeable sameResource(@Owning Closeable r1) {
    try {
      return r1;
    } finally {
      if (choice()) {
        return r1;
      }
    }
  }

  // OK: the finally block completes normally, so the try block's return statement returns r1.
  public @Owning Closeable notReplaced(@Owning Closeable r1) {
    try {
      return r1;
    } finally {
      choice();
    }
  }
}
