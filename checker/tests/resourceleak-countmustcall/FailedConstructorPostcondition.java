// Test input for ResourceLeakCountMustCallTest.

import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethodsOnException;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class FailedConstructorPostcondition {
  // Counted, but not verified because the Closer constructor, on which close() relies, does not
  // fulfill its contract.
  final @Owning Socket socket;

  FailedConstructorPostcondition(@Owning Socket socket) {
    this.socket = socket;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  @EnsuresCalledMethodsOnException(value = "this.socket", methods = "close")
  void close() {
    new Closer(this);
  }

  static class Closer {
    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    Closer(FailedConstructorPostcondition c) {}
  }
}
