// Test input for ResourceLeakCountMustCallTest.

import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class IndirectlyFailedHelperPostcondition {
  // Counted, but not verified because closeAll(), on which close() relies through
  // closeEverything(), does not fulfill its contract.
  final @Owning Socket socket;

  IndirectlyFailedHelperPostcondition(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() {
    closeEverything();
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void closeEverything() {
    Helper.closeAll(this);
  }

  static class Helper {
    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    static void closeAll(IndirectlyFailedHelperPostcondition c) {}
  }
}
