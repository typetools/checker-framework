// Test input for ResourceLeakCountMustCallTest.

import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class AnonymousOverrider {
  // Counted, but not verified: close() calls Cleaner.clean(), which can dispatch to the anonymous
  // class in AnonymousOverriderFactory, which relies on closeAll(), which does not fulfill its
  // contract.
  final @Owning Socket socket;

  final Cleaner cleaner;

  AnonymousOverrider(@Owning Socket socket, Cleaner cleaner) {
    this.socket = socket;
    this.cleaner = cleaner;
  }

  @EnsuresCalledMethods(value = "this.socket", methods = "close")
  void close() {
    cleaner.clean(this);
  }

  abstract static class Cleaner {
    @EnsuresCalledMethods(value = "#1.socket", methods = "close")
    abstract void clean(AnonymousOverrider c);
  }
}

class AnonymousOverriderHelper {
  @EnsuresCalledMethods(value = "#1.socket", methods = "close")
  static void closeAll(AnonymousOverrider c) {}
}

// The checker processes this class, which declares the anonymous class, after it processes
// closeAll().
class AnonymousOverriderFactory {
  static AnonymousOverrider.Cleaner make() {
    return new AnonymousOverrider.Cleaner() {
      @Override
      @EnsuresCalledMethods(value = "#1.socket", methods = "close")
      void clean(AnonymousOverrider c) {
        AnonymousOverriderHelper.closeAll(c);
      }
    };
  }
}
