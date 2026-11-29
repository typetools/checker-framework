// A call tests its receiver for nullness after evaluating its arguments, but before the method
// runs.  A receiver that is never null causes no NullPointerException, so a handler is reached only
// if the method throws.  See also resourceleak-npenotignored/ReceiverNullBeforeDispatch.java.

import java.io.*;
import org.checkerframework.checker.calledmethods.qual.*;

abstract class ReceiverNullBeforeDispatchThis {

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
    c.close();
  }
}
