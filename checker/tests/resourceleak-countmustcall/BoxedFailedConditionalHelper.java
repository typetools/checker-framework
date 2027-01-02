// Test input for ResourceLeakCountMustCallTest.

import java.io.IOException;
import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethodsIf;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class BoxedFailedConditionalHelper {
  // Counted, but not verified because tryClose(), on which close() relies, does not fulfill its
  // conditional contract for a false result:  it returns a boxed `false` without closing the
  // socket.
  final @Owning Socket socket;

  BoxedFailedConditionalHelper(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() throws IOException {
    if (tryClose()) {
      socket.close();
    }
  }

  @EnsuresCalledMethodsIf(expression = "this.socket", methods = "close", result = false)
  Boolean tryClose() {
    return false;
  }
}
