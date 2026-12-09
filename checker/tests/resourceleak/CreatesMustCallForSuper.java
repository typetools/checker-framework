// A call to a @CreatesMustCallFor("this") method through "super" resets the methods that have
// been called on "this", as a call through "this" does.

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
      // The Resource Leak Checker does not treat "super" as "this" when it checks whether the
      // enclosing method creates the obligation of the receiver.
      // :: error: [reset.not.owning]
      super.reset();
    }

    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    void superResetThenClose() {
      // :: error: [reset.not.owning]
      super.reset();
      close();
    }
  }
}
