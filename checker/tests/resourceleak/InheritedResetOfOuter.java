// A method whose @CreatesMustCallFor target is a qualified "Outer.this" resets the enclosing
// object of the class that declares the method.  A qualified superclass constructor invocation,
// such as "other.super()", can give a subclass a different enclosing object than its superclass.
// So a subclass method that declares @CreatesMustCallFor("Outer.this") does not cover a call of
// such an inherited method.

import java.io.IOException;
import java.io.InputStream;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("close")
class InheritedResetOfOuter {
  @Owning InputStream is;

  @EnsuresCalledMethods(value = "this.is", methods = "close")
  public void close() throws IOException {
    is.close();
  }

  @InheritableMustCall("dispose")
  class Resetter {
    void dispose() {}

    @CreatesMustCallFor("InheritedResetOfOuter.this")
    void resetOuter() {}

    @CreatesMustCallFor("InheritedResetOfOuter.this")
    void resetOuterDirectly() {
      resetOuter();
    }
  }

  class Child extends Resetter {
    Child(InheritedResetOfOuter other) {
      other.super();
    }

    // For `a.new Child(b)`, this method resets `a`, but resetOuter() resets `b`.
    @CreatesMustCallFor("InheritedResetOfOuter.this")
    void resetThroughSuper() {
      // :: error: [reset.not.owning]
      super.resetOuter();
    }

    @CreatesMustCallFor("InheritedResetOfOuter.this")
    void resetThroughThis() {
      // :: error: [reset.not.owning]
      resetOuter();
    }

    // resetOuter() resets an InheritedResetOfOuter, not this Child.
    @CreatesMustCallFor("this")
    void resetOuterThroughSuperAsThis() {
      // :: error: [reset.not.owning]
      super.resetOuter();
    }

    @CreatesMustCallFor("this")
    void resetOuterThroughThisAsThis() {
      // :: error: [reset.not.owning]
      resetOuter();
    }

    // The construction exemption covers only the object under construction, which is this Child.
    Child(InheritedResetOfOuter other, boolean b) {
      other.super();
      // :: error: [reset.not.owning]
      super.resetOuter();
      // :: error: [reset.not.owning]
      resetOuter();
    }
  }
}
