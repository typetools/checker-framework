// Test case for assigning an owning field when the right-hand side of the assignment resets the
// field, or resets the same field of a different object.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class ResetFieldInRhs {

  @InheritableMustCall("a")
  static class Foo {
    void a() {}

    @CreatesMustCallFor("this")
    Foo resetAndReturn() {
      return new Foo();
    }

    @CreatesMustCallFor("this")
    int resetAndInt() {
      return 0;
    }
  }

  @InheritableMustCall("b")
  static class Base {
    protected @Owning Foo f;

    @EnsuresCalledMethods(value = "this.f", methods = "a")
    void b() {
      this.f.a();
    }
  }

  static class Sub extends Base {

    static Foo makeFoo(int i, int j) {
      return new Foo();
    }

    @EnsuresCalledMethods(value = "#1", methods = "a")
    static int cleanup(Foo foo) {
      foo.a();
      return 0;
    }

    @CreatesMustCallFor("this")
    void cleanupAfterReset() {
      this.f = makeFoo(this.f.resetAndInt(), cleanup(this.f));
    }

    @CreatesMustCallFor("this")
    void cleanupBeforeReset() {
      // :: error: (required.method.not.called)
      this.f = makeFoo(cleanup(this.f), this.f.resetAndInt());
    }

    @CreatesMustCallFor("this")
    void cleanupBeforeResetThroughCast() {
      // :: error: (required.method.not.called)
      this.f = makeFoo(cleanup(this.f), ((Sub) this).f.resetAndInt());
    }

    @CreatesMustCallFor("this")
    void resetThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = ((Sub) this).f.resetAndReturn();
    }

    @CreatesMustCallFor("this")
    void resetThroughSuper() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = super.f.resetAndReturn();
    }

    @CreatesMustCallFor("this")
    void resetThroughImplicitThis() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = f.resetAndReturn();
    }
  }

  static class Outer extends Base {
    class Inner extends Base {
      @CreatesMustCallFor("this")
      void resetOuterField() {
        this.f.a();
        // The reset affects a different object than the one that the assignment overwrites.
        this.f = Outer.this.f.resetAndReturn();
      }

      @CreatesMustCallFor("this")
      void resetInnerField() {
        this.f.a();
        // :: error: (required.method.not.called)
        this.f = Inner.this.f.resetAndReturn();
      }
    }
  }
}
