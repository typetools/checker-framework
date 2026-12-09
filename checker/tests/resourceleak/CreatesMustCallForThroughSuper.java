// "super" denotes the same object as "this".  So, a @CreatesMustCallFor("this") method can call
// a @CreatesMustCallFor("this") method through "super", and it can re-assign an owning field
// through "super".  A constructor can call a @CreatesMustCallFor("this") method through "super"
// without a @CreatesMustCallFor annotation, but a lambda in a constructor cannot call a
// @CreatesMustCallFor("this") method through "super" or "this", because the lambda can run after
// construction.  The checker rejects the target "super", but it issues no other error at an owning
// field that a @CreatesMustCallFor("super") method re-assigns.

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CreatesMustCallForThroughSuper {

  @InheritableMustCall("close")
  static class Base {
    protected @Owning InputStream is;

    @CreatesMustCallFor("this")
    void reset() {}

    @EnsuresCalledMethods(value = "this.is", methods = "close")
    public void close() throws IOException {
      is.close();
    }
  }

  static class Sub extends Base {
    Runnable resetter;

    // :: error: [reset.not.owning]
    Runnable fieldInitializerResetter = () -> super.reset();

    Sub() {
      super.reset();
    }

    Sub(int i) {
      // :: error: [reset.not.owning]
      resetter = () -> super.reset();
    }

    Sub(long l) {
      // :: error: [reset.not.owning]
      resetter = () -> this.reset();
    }

    @CreatesMustCallFor("this")
    void thisReset() {
      this.reset();
    }

    @CreatesMustCallFor("this")
    void superReset() {
      super.reset();
    }

    void superResetWithoutCreatesMustCallFor() {
      // :: error: [reset.not.owning]
      super.reset();
    }

    @CreatesMustCallFor("this")
    void reassignThroughThis() throws IOException {
      if (this.is == null) {
        this.is = new FileInputStream("foo.txt");
      }
    }

    @CreatesMustCallFor("this")
    void reassignThroughSuper() throws IOException {
      if (super.is == null) {
        super.is = new FileInputStream("foo.txt");
      }
    }

    @CreatesMustCallFor("super")
    // :: error: [createsmustcallfor.target.unparsable]
    void reassignThroughSuperCreatesMustCallForSuper() throws IOException {
      if (super.is == null) {
        super.is = new FileInputStream("foo.txt");
      }
    }

    @CreatesMustCallFor("super")
    // :: error: [createsmustcallfor.target.unparsable]
    void reassignThroughThisCreatesMustCallForSuper() throws IOException {
      if (this.is == null) {
        this.is = new FileInputStream("foo.txt");
      }
    }

    // :: error: [missing.creates.mustcall.for]
    void reassignThroughSuperWithoutCreatesMustCallFor() throws IOException {
      if (super.is == null) {
        super.is = new FileInputStream("foo.txt");
      }
    }

    class Inner {
      // The checker does not match the qualified receiver to the target "Sub.this".
      @CreatesMustCallFor("Sub.this")
      // :: error: [incompatible.creates.mustcall.for]
      void reassignThroughQualifiedSuper() throws IOException {
        if (Sub.super.is == null) {
          Sub.super.is = new FileInputStream("foo.txt");
        }
      }

      // The checker does not match the qualified receiver to the target "Sub.this".
      @CreatesMustCallFor("Sub.this")
      // :: error: [incompatible.creates.mustcall.for]
      void reassignThroughQualifiedThis() throws IOException {
        if (Sub.this.is == null) {
          Sub.this.is = new FileInputStream("foo.txt");
        }
      }
    }
  }
}
