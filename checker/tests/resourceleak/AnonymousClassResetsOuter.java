// An initializer of an anonymous class that calls a method of the anonymous class whose
// @CreatesMustCallFor target is a qualified "Outer.this" resets the enclosing object, not the
// anonymous object.  The call needs no @CreatesMustCallFor only if the enclosing object is under
// construction.

import java.io.IOException;
import java.io.InputStream;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("close")
class AnonymousClassResetsOuter {
  @Owning InputStream is;

  @EnsuresCalledMethods(value = "this.is", methods = "close")
  public void close() throws IOException {
    is.close();
  }

  AnonymousClassResetsOuter() {
    new Object() {
      {
        resetOuter();
      }

      @CreatesMustCallFor("AnonymousClassResetsOuter.this")
      void resetOuter() {}
    };
  }

  AnonymousClassResetsOuter(int i) {
    new Object() {
      {
        // Both the anonymous object and the enclosing object are under construction.
        resetBoth();
      }

      @CreatesMustCallFor({"this", "AnonymousClassResetsOuter.this"})
      void resetBoth() {}
    };
  }

  void resetBothInAnonymousClassInitializer() {
    new Object() {
      {
        // The anonymous object is under construction, but the enclosing object is not.
        // :: error: [reset.not.owning]
        resetBoth();
      }

      @CreatesMustCallFor({"this", "AnonymousClassResetsOuter.this"})
      void resetBoth() {}
    };
  }

  void resetOuterInAnonymousClassInitializer() {
    new Object() {
      {
        // :: error: [reset.not.owning]
        resetOuter();
      }

      @CreatesMustCallFor("AnonymousClassResetsOuter.this")
      void resetOuter() {}
    };
  }

  void resetOuterThroughThisInAnonymousClassInitializer() {
    new Object() {
      {
        // :: error: [reset.not.owning]
        this.resetOuter();
      }

      @CreatesMustCallFor("AnonymousClassResetsOuter.this")
      void resetOuter() {}
    };
  }
}
