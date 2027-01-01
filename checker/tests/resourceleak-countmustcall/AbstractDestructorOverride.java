// Test input for ResourceLeakCountMustCallTest.

import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
abstract class AbstractDestructorOverride {
  // Counted, but not verified: close() can dispatch to Sub.close(), which inherits the
  // postcondition of close() but does not close the field.
  final @Owning Socket socket;

  AbstractDestructorOverride(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  abstract void close();

  static class Sub extends AbstractDestructorOverride {
    Sub(@Owning Socket socket) {
      super(socket);
    }

    @Override
    void close() {}
  }
}
