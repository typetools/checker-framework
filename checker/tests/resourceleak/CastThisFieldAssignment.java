// Test case for assigning an owning field through a cast of `this` outside a constructor.  The
// cast does not change which object the receiver denotes.

import java.io.*;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("close")
class CastThisFieldAssignment implements Closeable {
  private @Owning InputStream is;

  CastThisFieldAssignment(@Owning InputStream is) {
    this.is = is;
  }

  @CreatesMustCallFor("this")
  void replace(@Owning InputStream other) throws IOException {
    is.close();
    ((CastThisFieldAssignment) this).is = other;
  }

  // :: error: (missing.creates.mustcall.for)
  void replaceWithoutAnnotation(@Owning InputStream other) throws IOException {
    is.close();
    ((CastThisFieldAssignment) this).is = other;
  }

  @EnsuresCalledMethods(value = "this.is", methods = "close")
  public void close() throws IOException {
    is.close();
  }
}
