// Tests that -AresourceLeakIgnoredExceptions=default,... keeps the default treatment of the
// addSuppressed() call in a try-with-resources statement:  its IllegalArgumentException edge,
// which execution takes only if close() throws the very exception that the statement is
// propagating, is ignored.  This is the control for
// checker/tests/resourceleak-nodefaultignoredexceptions/TryWithResourcesSelfSuppression.java,
// whose option omits `default` and ignores exactly RuntimeException, NullPointerException, and
// Error, so the IllegalArgumentException edge remains and a leak of `c` is reported.

import java.io.*;
import org.checkerframework.checker.mustcall.qual.*;

abstract class TryWithResourcesSelfSuppression {

  public abstract @Owning Closeable allocWithoutException();

  public abstract void mightThrow() throws IOException;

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
}
