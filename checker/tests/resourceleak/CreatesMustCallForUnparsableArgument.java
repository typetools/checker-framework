// Test case for a @CreatesMustCallFor("#1") method that a `this` receiver invokes with an argument
// that is not a Java expression that the checker can represent.  The checker issues only the
// createsmustcallfor.target.unparsable error, not also a reset.not.owning error.

import java.io.*;
import org.checkerframework.checker.mustcall.qual.*;

class CreatesMustCallForUnparsableArgument {

  @CreatesMustCallFor("#1")
  void reset(Holder h) {}

  void callWithCast(Holder h) {
    // :: error: [createsmustcallfor.target.unparsable]
    this.reset((Holder) h);
  }

  void callWithCastImplicitThis(Holder h) {
    // :: error: [createsmustcallfor.target.unparsable]
    reset((Holder) h);
  }

  @InheritableMustCall("close")
  static class Holder implements Closeable {
    @Override
    public void close() {}
  }
}
