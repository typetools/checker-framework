// Test input for ResourceLeakCountMustCallTest.

import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

// The checker processes this class before HelperClassFirst, whose destructor calls closeAll().
class HelperClassFirstHelper {
  @EnsuresCalledMethods(value = "#1.socket", methods = "close")
  static void closeAll(HelperClassFirst c) {}
}

@InheritableMustCall("close")
class HelperClassFirst {
  // Counted, but not verified because closeAll(), on which close() relies, does not fulfill its
  // contract.
  final @Owning Socket socket;

  HelperClassFirst(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() {
    HelperClassFirstHelper.closeAll(this);
  }
}
