// Test input for ResourceLeakCountMustCallTest.

import java.io.IOException;
import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethodsIf;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class BoxedImpossibleConditionalHelper {
  // Counted and verified:  tryClose() never returns true, so its conditional contract for a true
  // result holds, even though its `false` is boxed.
  final @Owning Socket socket;

  BoxedImpossibleConditionalHelper(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() throws IOException {
    if (!tryClose()) {
      socket.close();
    }
  }

  @EnsuresCalledMethodsIf(expression = "this.socket", methods = "close", result = true)
  Boolean tryClose() {
    return false;
  }
}
