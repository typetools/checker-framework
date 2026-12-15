// Tests for cases where a finally block discards the value that a `return` statement in the try
// block or a catch block returns.  The finally block does so by a `return` statement, or by a
// `break` or `continue` statement whose target is outside the finally block.  The value of the
// discarded `return` statement never reaches the caller, so the method must fulfill its obligation.

import java.io.*;
import org.checkerframework.checker.mustcall.qual.*;

abstract class FinallyReplacesReturn {

  public abstract boolean choice();

  // alloc() throws no checked exception, so that a leak in these tests is not due to an exception
  // that alloc() throws in a finally block.
  public abstract @Owning Closeable alloc();

  // The Resource Leak Checker ignores unchecked exceptions, so a test of a catch block needs a
  // checked exception.
  public abstract void mayThrow() throws IOException;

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

  public @Owning Closeable replacedByContinue() {
    while (choice()) {
      try {
        // :: error: [required.method.not.called]
        return alloc();
      } finally {
        continue;
      }
    }
    return alloc();
  }

  public @Owning Closeable replacedByLabeledBreak() {
    outer:
    while (choice()) {
      while (choice()) {
        try {
          // :: error: [required.method.not.called]
          return alloc();
        } finally {
          break outer;
        }
      }
    }
    return alloc();
  }

  // OK: each labeled break statement exits only a statement within the finally block, so the
  // finally block completes normally.
  public @Owning Closeable labeledBreakWithinFinally(@Owning Closeable r1) {
    try {
      return r1;
    } finally {
      inner:
      while (choice()) {
        break inner;
      }
      block:
      {
        if (choice()) {
          break block;
        }
        choice();
      }
    }
  }

  public @Owning Closeable replacedInCatch() {
    try {
      mayThrow();
    } catch (IOException e) {
      // :: error: [required.method.not.called]
      return alloc();
    } finally {
      return alloc();
    }
  }

  public @Owning Closeable replacedByOuterFinally() {
    try {
      try {
        // :: error: [required.method.not.called]
        return alloc();
      } finally {
        choice();
      }
    } finally {
      return alloc();
    }
  }

  // OK: the return statements are in the bodies of a lambda expression and a class, so they do not
  // make the finally block complete abruptly.
  public @Owning Closeable returnInLambdaOrClassWithinFinally(@Owning Closeable r1) {
    try {
      return r1;
    } finally {
      Runnable lambda =
          () -> {
            return;
          };
      Runnable anonymous =
          new Runnable() {
            @Override
            public void run() {
              return;
            }
          };
      lambda.run();
      anonymous.run();
    }
  }
}
