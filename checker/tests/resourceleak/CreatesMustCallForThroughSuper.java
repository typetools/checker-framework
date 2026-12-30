// "super" denotes the same object as "this".  So, a @CreatesMustCallFor("this") method can call
// a @CreatesMustCallFor("this") method through "super", and it can re-assign an owning field
// through "super".  A constructor can call a @CreatesMustCallFor("this") method through "super"
// without a @CreatesMustCallFor annotation, but a lambda in a constructor cannot call a
// @CreatesMustCallFor("this") method through "super" or "this", nor re-assign an owning field
// through "super" or "this", because the lambda can run after construction.  Likewise, a lambda
// in a @CreatesMustCallFor("this") method cannot call a @CreatesMustCallFor("this") method,
// nor re-assign an owning field, because the lambda can run after the method returns; nor can an
// initializer of a local class, which can run after the method returns.  Neither can
// code that runs while some other object is being constructed, such as an initializer of an
// anonymous class or the constructor of an inner class, call a @CreatesMustCallFor("this") method
// of the enclosing object or re-assign an owning field of the enclosing object, unless the
// enclosing object is itself under construction:  an initializer of an anonymous class in a
// constructor runs during the construction of the enclosing object.  The checker rejects the target
// "super", but it issues no other error at an owning field that a @CreatesMustCallFor("super")
// method re-assigns.  In an inner class, the checker distinguishes the object that "this" or
// "super" denotes from the enclosing object that "Outer.this" or "Outer.super" denotes.

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Supplier;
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

    // :: error: [missing.creates.mustcall.for]
    Sub(short s) {
      resetter =
          () -> {
            try {
              if (super.is == null) {
                super.is = new FileInputStream("foo.txt");
              }
            } catch (IOException e) {
            }
          };
    }

    // :: error: [missing.creates.mustcall.for]
    Sub(byte b) {
      resetter =
          () -> {
            try {
              if (this.is == null) {
                this.is = new FileInputStream("foo.txt");
              }
            } catch (IOException e) {
            }
          };
    }

    // "Sub.super" denotes the object under construction, as "super" does.
    Sub(String s) {
      Sub.super.reset();
    }

    Sub(char c) {
      new Object() {
        {
          Sub.this.reset();
          reset();
        }
      };
    }

    Sub(float f) {
      new Object() {
        {
          try {
            if (is == null) {
              is = new FileInputStream("foo.txt");
            }
          } catch (IOException e) {
          }
        }
      };
    }

    Sub(double d) {
      resetter =
          () ->
              new Object() {
                {
                  // :: error: [reset.not.owning]
                  reset();
                }
              };
    }

    Sub(boolean b) {
      resetter =
          new Runnable() {
            @Override
            public void run() {
              // :: error: [reset.not.owning]
              reset();
            }
          };
    }

    void resetInAnonymousClassInitializer() {
      new Object() {
        {
          // :: error: [reset.not.owning]
          Sub.this.reset();
          // :: error: [reset.not.owning]
          reset();
        }
      };
    }

    // :: error: [missing.creates.mustcall.for]
    void reassignInAnonymousClassInitializer() {
      new Object() {
        {
          try {
            if (is == null) {
              is = new FileInputStream("foo.txt");
            }
          } catch (IOException e) {
          }
        }
      };
    }

    Base reassignAnonymousObjectInItsInitializer() {
      return new Base() {
        {
          try {
            if (is == null) {
              is = new FileInputStream("foo.txt");
            }
          } catch (IOException e) {
          }
        }
      };
    }

    Base resetAnonymousObjectInItsInitializer() {
      return new Base() {
        {
          reset();
        }
      };
    }

    @CreatesMustCallFor("this")
    void thisReset() {
      this.reset();
    }

    @CreatesMustCallFor("this")
    void superReset() {
      super.reset();
    }

    @CreatesMustCallFor("this")
    void qualifiedSuperReset() {
      Sub.super.reset();
    }

    // A reset through "this", "super", or "Sub.super" discards the fact that close() was called.
    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    // :: error: [contracts.postcondition]
    void closeThenThisReset() throws IOException {
      this.close();
      this.reset();
    }

    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    // :: error: [contracts.postcondition]
    void closeThenSuperReset() throws IOException {
      this.close();
      super.reset();
    }

    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    // :: error: [contracts.postcondition]
    void closeThenQualifiedSuperReset() throws IOException {
      this.close();
      Sub.super.reset();
    }

    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    void superResetThenClose() throws IOException {
      super.reset();
      this.close();
    }

    @CreatesMustCallFor("this")
    void deferSuperReset() {
      // :: error: [reset.not.owning]
      resetter = () -> super.reset();
    }

    @CreatesMustCallFor("this")
    void deferThisReset() {
      // :: error: [reset.not.owning]
      resetter = () -> this.reset();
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

    // The target "super" is rejected at a call, whatever the receiver of the call is.
    @CreatesMustCallFor("#1")
    void callCreatesMustCallForSuperOnOther(Sub other) throws IOException {
      // :: error: [createsmustcallfor.target.unparsable]
      other.reassignThroughSuperCreatesMustCallForSuper();
    }

    @CreatesMustCallFor("this")
    void callCreatesMustCallForSuperOnThis() throws IOException {
      // :: error: [createsmustcallfor.target.unparsable]
      this.reassignThroughSuperCreatesMustCallForSuper();
    }

    @CreatesMustCallFor("this")
    // :: error: [missing.creates.mustcall.for]
    void deferReassignThroughThis() {
      resetter =
          () -> {
            try {
              if (this.is == null) {
                this.is = new FileInputStream("foo.txt");
              }
            } catch (IOException e) {
            }
          };
    }

    // An initializer of an anonymous class runs while the method runs.
    @CreatesMustCallFor("this")
    void resetInAnonymousClassInitializerOfCreatesMustCallForMethod() {
      new Object() {
        {
          Sub.this.reset();
        }
      };
    }

    @CreatesMustCallFor("this")
    void reassignInAnonymousClassInitializerOfCreatesMustCallForMethod() {
      new Object() {
        {
          try {
            if (Sub.this.is == null) {
              Sub.this.is = new FileInputStream("foo.txt");
            }
          } catch (IOException e) {
          }
        }
      };
    }

    // An initializer of a local class can run after the method returns.
    @CreatesMustCallFor("this")
    Supplier<Object> deferResetInLocalClassInitializer() {
      class Local {
        {
          // :: error: [reset.not.owning]
          Sub.this.reset();
        }
      }
      return Local::new;
    }

    @CreatesMustCallFor("this")
    // :: error: [missing.creates.mustcall.for]
    Supplier<Object> deferReassignInLocalClassInitializer() {
      class Local {
        {
          try {
            if (Sub.this.is == null) {
              Sub.this.is = new FileInputStream("foo.txt");
            }
          } catch (IOException e) {
          }
        }
      }
      return Local::new;
    }

    // :: error: [missing.creates.mustcall.for]
    void reassignThroughSuperWithoutCreatesMustCallFor() throws IOException {
      if (super.is == null) {
        super.is = new FileInputStream("foo.txt");
      }
    }

    class Inner {
      Inner() {
        // :: error: [reset.not.owning]
        reset();
      }

      @CreatesMustCallFor("Sub.this")
      void reassignThroughQualifiedSuper() throws IOException {
        if (Sub.super.is == null) {
          Sub.super.is = new FileInputStream("foo.txt");
        }
      }

      // "Sub.super" denotes the enclosing Sub object, which "Sub.this" also denotes.
      @CreatesMustCallFor("Sub.this")
      void resetThroughQualifiedSuper() {
        Sub.super.reset();
      }

      @CreatesMustCallFor("Sub.this")
      void reassignThroughQualifiedThis() throws IOException {
        if (Sub.this.is == null) {
          Sub.this.is = new FileInputStream("foo.txt");
        }
      }

      @CreatesMustCallFor("Sub.this")
      // :: error: [missing.creates.mustcall.for]
      Runnable deferReassignThroughQualifiedThis() {
        return () -> {
          try {
            Sub.this.is.close();
            Sub.this.is = new FileInputStream("foo.txt");
          } catch (IOException e) {
          }
        };
      }

      @CreatesMustCallFor("Sub.this")
      void reassignThroughImplicitThis() throws IOException {
        if (is == null) {
          is = new FileInputStream("foo.txt");
        }
      }

      // The field belongs to the enclosing Sub object, not to this Inner object.
      // Inner has no must-call methods, so "this" is also an invalid target.
      @CreatesMustCallFor("this")
      // :: error: [incompatible.creates.mustcall.for] :: error:
      // [creates.mustcall.for.invalid.target]
      void reassignThroughImplicitThisCreatesMustCallForThis() throws IOException {
        if (is == null) {
          is = new FileInputStream("foo.txt");
        }
      }
    }

    class InnerSub extends Base {
      // "Sub.super" denotes the enclosing Sub object, which is not under construction.
      InnerSub() {
        // :: error: [reset.not.owning]
        Sub.super.reset();
      }

      // "Sub.super" denotes the enclosing Sub object, not this InnerSub object.
      @CreatesMustCallFor("this")
      void resetOuterThroughQualifiedSuperCreatesMustCallForThis() {
        // :: error: [reset.not.owning]
        Sub.super.reset();
      }

      @CreatesMustCallFor("Sub.this")
      void resetOuterThroughQualifiedSuper() {
        Sub.super.reset();
      }

      // "super" denotes this InnerSub object, not the enclosing Sub object.
      @CreatesMustCallFor("Sub.this")
      // :: error: [incompatible.creates.mustcall.for]
      void reassignThroughSuperCreatesMustCallForOuter() throws IOException {
        if (super.is == null) {
          super.is = new FileInputStream("foo.txt");
        }
      }

      @CreatesMustCallFor("this")
      void reassignThroughSuperCreatesMustCallForThis() throws IOException {
        if (super.is == null) {
          super.is = new FileInputStream("foo.txt");
        }
      }

      @CreatesMustCallFor("Sub.this")
      void reassignOuterThroughQualifiedSuper() throws IOException {
        if (Sub.super.is == null) {
          Sub.super.is = new FileInputStream("foo.txt");
        }
      }
    }
  }

  @InheritableMustCall("close")
  interface Resettable {
    @CreatesMustCallFor("this")
    default void resetDefault() {}

    void close() throws IOException;
  }

  // An interface-qualified "super", such as "Resettable.super", denotes "this":  the interface
  // name selects a default method, not an enclosing object.
  static class ResettableSub extends Base implements Resettable {
    ResettableSub() {
      Resettable.super.resetDefault();
    }

    @CreatesMustCallFor("this")
    void qualifiedSuperReset() {
      Resettable.super.resetDefault();
    }

    @CreatesMustCallFor("this")
    @EnsuresCalledMethods(value = "this", methods = "close")
    // :: error: [contracts.postcondition]
    void closeThenQualifiedSuperReset() throws IOException {
      this.close();
      Resettable.super.resetDefault();
    }

    class InnerOfResettableSub {
      // "Resettable.super" can qualify only a direct superinterface of the innermost enclosing
      // class, so it cannot denote an enclosing object; "ResettableSub.super" denotes one.
      @CreatesMustCallFor("ResettableSub.this")
      void resetOuterThroughQualifiedSuper() {
        ResettableSub.super.reset();
      }
    }
  }
}
