// Test case that the Resource Leak Checker reads a @CalledMethodsPredicate that the store holds
// after close() is called on a value whose type is a predicate.

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CalledMethodsPredicateClose {

  void closeParameter(@Owning @CalledMethodsPredicate("true") InputStream is) throws IOException {
    is.close();
  }

  // :: error: (required.method.not.called)
  void doNotCloseParameter(@Owning @CalledMethodsPredicate("true") InputStream is) {}

  @InheritableMustCall("close")
  static class Holder implements Closeable {
    private @Owning @CalledMethodsPredicate("true") InputStream is;

    Holder(@Owning InputStream is) {
      this.is = is;
    }

    @CreatesMustCallFor("this")
    void replace(@Owning InputStream other) throws IOException {
      is.close();
      is = other;
    }

    @CreatesMustCallFor("this")
    void replaceWithoutClosing(@Owning InputStream other) {
      // :: error: (required.method.not.called)
      is = other;
    }

    @EnsuresCalledMethods(value = "this.is", methods = "close")
    public void close() throws IOException {
      is.close();
    }
  }
}
