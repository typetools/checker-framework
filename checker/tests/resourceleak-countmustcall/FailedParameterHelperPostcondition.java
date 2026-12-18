// Test input for ResourceLeakCountMustCallTest.

import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class FailedParameterHelperPostcondition {
  // Counted, but not verified because closeQuietly(), on which close() relies, does not fulfill
  // its contract about its parameter.
  final @Owning Socket socket;

  FailedParameterHelperPostcondition(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() {
    closeQuietly(socket);
  }

  @EnsuresCalledMethods(value = "#1", methods = "close")
  static void closeQuietly(Socket s) {}
}
