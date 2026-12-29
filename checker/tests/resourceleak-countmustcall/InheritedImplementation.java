// Test input for ResourceLeakCountMustCallTest.

import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class InheritedImplementation {
  // Counted, but not verified: close() calls Cleaner.clean(), which can dispatch to Base.clean()
  // in an instance of Sub, and Base.clean() relies on closeAll(), which does not fulfill its
  // contract.
  final @Owning Socket socket;

  final Cleaner cleaner;

  InheritedImplementation(@Owning Socket socket, Cleaner cleaner) {
    this.socket = socket;
    this.cleaner = cleaner;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() {
    cleaner.clean(this);
  }

  interface Cleaner {
    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    void clean(InheritedImplementation c);
  }

  // Base.clean() does not override Cleaner.clean(), but it implements Cleaner.clean() in Sub.
  static class Base {
    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    public void clean(InheritedImplementation c) {
      closeAll(c);
    }

    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    static void closeAll(InheritedImplementation c) {}
  }

  static class Sub extends Base implements Cleaner {}
}
