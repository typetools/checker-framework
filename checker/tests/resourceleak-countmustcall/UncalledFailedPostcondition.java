// Test input for ResourceLeakCountMustCallTest.

import java.io.IOException;
import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class UncalledFailedPostcondition {
  // Counted and verified: close() closes it.  The failing postcondition of maybeClose() does not
  // matter, because close() does not call maybeClose().
  final @Owning Socket socket;

  boolean flag;

  UncalledFailedPostcondition(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() throws IOException {
    socket.close();
  }

  @SuppressWarnings("contracts.postcondition") // test input
  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void maybeClose() throws IOException {
    if (flag) {
      socket.close();
    }
  }
}
