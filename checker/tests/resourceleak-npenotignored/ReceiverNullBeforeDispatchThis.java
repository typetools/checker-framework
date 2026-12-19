// A call tests its receiver for nullness after evaluating its arguments, but before the method
// runs.  A receiver that is never null causes no NullPointerException, so a handler is reached only
// if the method throws.  This test runs with an ignored-exceptions list that omits
// NullPointerException, so the Resource Leak Checker analyzes the edges to the handler.  See also
// ReceiverNullBeforeDispatch.java.

import java.io.*;
import org.checkerframework.checker.calledmethods.qual.*;

abstract class ReceiverNullBeforeDispatchThis {

  @EnsuresCalledMethods(value = "#1", methods = "close")
  @EnsuresCalledMethodsOnException(value = "#1", methods = "close")
  abstract void closeOnException(Closeable c);

  void thisReceiver() throws IOException {
    // `this` is never null, so the handler is reached only if closeOnException throws.
    Closeable c = new FileInputStream("file.txt");
    try {
      this.closeOnException(c);
    } catch (NullPointerException e) {
      return;
    }
  }
}
