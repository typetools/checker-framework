// Test input for ResourceLeakCountMustCallTest.

import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class FailedOverriderHelperPostcondition {
  // Counted, but not verified: close() calls Cleaner.clean(), which can dispatch to
  // BadCleaner.clean(), which relies on closeAll(), which does not fulfill its contract.
  final @Owning Socket socket;

  final Cleaner cleaner;

  FailedOverriderHelperPostcondition(@Owning Socket socket, Cleaner cleaner) {
    this.socket = socket;
    this.cleaner = cleaner;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() {
    cleaner.clean(this);
  }

  abstract static class Cleaner {
    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    abstract void clean(FailedOverriderHelperPostcondition c);
  }

  static class BadCleaner extends Cleaner {
    @Override
    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    void clean(FailedOverriderHelperPostcondition c) {
      closeAll(c);
    }

    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    void closeAll(FailedOverriderHelperPostcondition c) {}
  }
}
