// Test input for ResourceLeakCountMustCallTest.

import java.io.IOException;
import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethodsOnException;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

class SuperCallInDestructorBase {
  @EnsuresCalledMethods(value = "#1.socket", methods = "close")
  @EnsuresCalledMethodsOnException(value = "#1.socket", methods = "close")
  void clean(SuperCallInDestructor c) throws IOException {
    c.socket.close();
  }
}

@InheritableMustCall("close")
class SuperCallInDestructor extends SuperCallInDestructorBase {
  // Counted and verified: close() calls the superclass's clean(), which closes it.  The failing
  // postcondition of the overriding clean() does not matter, because close() does not call it.
  final @Owning Socket socket;

  SuperCallInDestructor(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() throws IOException {
    super.clean(this);
  }

  @Override
  @SuppressWarnings("contracts.postcondition") // test input
  @EnsuresCalledMethods(value = "#1.socket", methods = "close")
  @EnsuresCalledMethodsOnException(value = "#1.socket", methods = "close")
  void clean(SuperCallInDestructor c) {}
}
