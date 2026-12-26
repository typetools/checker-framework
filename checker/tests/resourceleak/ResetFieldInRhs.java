// Test case for assigning an owning field when the right-hand side of the assignment resets the
// field, or resets the same field of a different object.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;
import org.checkerframework.dataflow.qual.SideEffectFree;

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

    // Because this method is annotated as @SideEffectFree, only its @CreatesMustCallFor annotation
    // makes a call to it discard the methods called on the field.
    @SideEffectFree
    @CreatesMustCallFor("this.f")
    int resetF() {
      return 0;
    }

    @CreatesMustCallFor("this")
    void nestedReset() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = makeFoo(this.resetF(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedResetThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      this.f = makeFoo(((Sub) this).resetF(), 0);
    }

    @CreatesMustCallFor("this")
    void nestedResetThroughCastAssignThroughCast() {
      this.f.a();
      // :: error: (required.method.not.called)
      ((Sub) this).f = makeFoo(((Sub) this).resetF(), 0);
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

    class ResetsOuter extends Base {
      @CreatesMustCallFor("Outer.this.f")
      Foo resetOuterF() {
        return new Foo();
      }
    }

    class InheritsResetsOuter extends ResetsOuter {
      @CreatesMustCallFor("this")
      void replaceField() {
        this.f.a();
        // The reset affects a field of the enclosing object, not of `this`.
        this.f = this.resetOuterF();
      }
    }

    @CreatesMustCallFor("this")
    void resetThroughInner(ResetsOuter inner) {
      this.f.a();
      // The enclosing object of `inner` might be `this`.
      // :: error: (required.method.not.called)
      this.f = inner.resetOuterF();
    }
  }

  static class OuterSub extends Outer {
    class InnerOfSub extends ResetsOuter {
      @CreatesMustCallFor("OuterSub.this")
      void replaceOuterField() {
        OuterSub.this.f.a();
        // `Outer.this` in the superclass is the same object as `OuterSub.this`.
        // :: error: (required.method.not.called)
        OuterSub.this.f = this.resetOuterF();
      }
    }
  }
}
