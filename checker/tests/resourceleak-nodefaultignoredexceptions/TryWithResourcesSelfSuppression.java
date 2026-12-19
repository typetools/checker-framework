// Tests that -AresourceLeakIgnoredExceptions without `default` does not ignore the edges of the
// addSuppressed() call in a try-with-resources statement as a whole.  The option ignores exactly
// RuntimeException, so the IllegalArgumentException edge of the addSuppressed() call remains,
// and along it, `c` is never closed.  Compare with
// checker/tests/resourceleak-extraignoredexceptions/TryWithResourcesSelfSuppression.java, whose
// option contains `default`, and which issues no diagnostic.

import java.io.*;
import org.checkerframework.checker.mustcall.qual.*;

abstract class TryWithResourcesSelfSuppression {

  public abstract @Owning Closeable allocWithoutException();

  public abstract void mightThrow() throws IOException;

  void closedInHandlerAroundTryWithResources() throws IOException {
    // :: error: (required.method.not.called)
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
