// A call to a @CreatesMustCallFor("this") method through "super" resets the set of methods that
// the code has called on "this", as a call through "this" does.

import java.io.Closeable;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CreatesMustCallForSuper {

  @InheritableMustCall("close")
  static class Base implements Closeable {
    @CreatesMustCallFor("this")
    void reset() {}

    @Override
    public void close() {}
  }

  static class Sub extends Base {
    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    // :: error: [contracts.postcondition]
    void closeThenThisReset() {
      close();
      this.reset();
    }

    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    // :: error: [contracts.postcondition]
    void closeThenSuperReset() {
      close();
      super.reset();
    }

    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    void superResetThenClose() {
      super.reset();
      close();
    }
  }
}
