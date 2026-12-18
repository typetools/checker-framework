// Test input for ResourceLeakCountMustCallTest.

import java.io.IOException;
import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class LambdaInDestructor {
  // Counted and verified: close() closes it.  The failing postconditions of maybeClose() and
  // maybeCloseAgain() do not matter, because close() only creates a lambda and an anonymous class
  // that call them, and its verification does not rely on their postconditions.
  final @Owning Socket socket;

  boolean flag;

  LambdaInDestructor(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() throws IOException {
    Runnable unused = () -> maybeClose();
    Runnable unused2 =
        new Runnable() {
          @Override
          public void run() {
            maybeCloseAgain();
          }
        };
    socket.close();
  }

  @SuppressWarnings("contracts.postcondition") // test input
  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void maybeClose() {}

  @SuppressWarnings("contracts.postcondition") // test input
  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void maybeCloseAgain() {}
}
