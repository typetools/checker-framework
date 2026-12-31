// Test case for calling methods on an owning field of `this` and on the same field of an enclosing
// object.  The called methods are side-effect-free, so a call does not discard what is known about
// the other field.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;
import org.checkerframework.dataflow.qual.SideEffectFree;

class SameFieldOfEnclosingObject {

  @InheritableMustCall({"a1", "a2"})
  static class Foo {
    @SideEffectFree
    void a1() {}

    @SideEffectFree
    void a2() {}

    @SideEffectFree
    @EnsuresCalledMethods(
        value = "this",
        methods = {"a1", "a2"})
    void both() {
      this.a1();
      this.a2();
    }

    @SideEffectFree
    @EnsuresCalledMethods(value = "this", methods = "a1")
    void onlyA1() {
      this.a1();
    }

    @EnsuresCalledMethods(
        value = "#2.f",
        methods = {"a1", "a2"})
    void closeFieldOf(Foo ignored, Base owner) {
      owner.b();
    }

    @SideEffectFree
    void use(Foo ignored, int alsoIgnored) {}
  }

  @EnsuresCalledMethods(
      value = "#1.f",
      methods = {"a1", "a2"})
  static int closeFieldAndReturnZero(Base owner) {
    owner.b();
    return 0;
  }

  @InheritableMustCall("b")
  static class Base {
    protected @Owning Foo f;

    @EnsuresCalledMethods(
        value = "this.f",
        methods = {"a1", "a2"})
    void b() {
      this.f.a1();
      this.f.a2();
    }
  }

  static class Outer extends Base {
    class Inner extends Base {
      @CreatesMustCallFor("this")
      void closeOuterThenInner() {
        Outer.this.f.a1();
        Outer.this.f.a2();
        this.f.a1();
        this.f.a2();
        this.f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void closeInnerThenOuter() {
        this.f.a1();
        this.f.a2();
        Outer.this.f.a1();
        Outer.this.f.a2();
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void closePartlyOuterThenInner() {
        Outer.this.f.a1();
        this.f.a2();
        // :: error: (required.method.not.called)
        this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void closePartlyInnerThenOuter() {
        this.f.a1();
        Outer.this.f.a2();
        // :: error: (required.method.not.called)
        this.f = new Foo();
      }

      // The postcondition of the call on `this.f` is about `this.f`, so it is retained even though
      // the facts about `Outer.this.f` are discarded.

      @CreatesMustCallFor("this")
      void closePartlyOuterThenInnerByPostcondition() {
        Outer.this.f.a1();
        this.f.both();
        this.f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void closePartlyInnerThenOuterByPostcondition() {
        this.f.a1();
        Outer.this.f.both();
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void closePartlyOuterThenInnerPartlyByPostcondition() {
        Outer.this.f.a2();
        this.f.onlyA1();
        // :: error: (required.method.not.called)
        this.f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void closeOuterThenInnerThenOverwriteOuter() {
        Outer.this.f.a1();
        Outer.this.f.a2();
        this.f.a1();
        this.f.a2();
        // This is a false positive:  a store has facts about only one of the two fields.
        // :: error: (required.method.not.called)
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      @CreatesMustCallFor("Outer.this")
      void closeOuterByPostconditionWhileReassigningInner() {
        this.f.a1();
        this.f.a2();
        // The call is on the original value of `this.f`, so it does not accumulate into `this.f`,
        // and the postcondition about `Outer.this.f` is retained.
        this.f.closeFieldOf(this.f = new Foo(), Outer.this);
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      @CreatesMustCallFor("Outer.this")
      void closeOuterInArgumentAfterReassigningInner() {
        this.f.both();
        // The call to `use` is on the original value of `this.f`, so it does not discard the facts
        // about `Outer.this.f` that evaluating the second argument establishes.
        this.f.use(this.f = new Foo(), closeFieldAndReturnZero(Outer.this));
        Outer.this.f = new Foo();
      }
    }

    // This class is both nested in and a subclass of Outer.  In it, `super.f` is the same field as
    // `this.f`, not as `Outer.this.f`.
    class InnerExtendsOuter extends Outer {
      @CreatesMustCallFor("Outer.this")
      void closeSuperThenOverwriteOuter() {
        super.f.a1();
        super.f.a2();
        // :: error: (required.method.not.called)
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void closeSuperByPostconditionThenOverwriteOuter() {
        super.b();
        // :: error: (required.method.not.called)
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void closeOuterThenOverwriteSuper() {
        Outer.this.f.a1();
        Outer.this.f.a2();
        // :: error: (required.method.not.called)
        super.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void closePartlyOuterThenSuper() {
        Outer.this.f.a1();
        super.f.a2();
        // :: error: (required.method.not.called)
        this.f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void closePartlySuperThenOuter() {
        super.f.a1();
        Outer.this.f.a2();
        // :: error: (required.method.not.called)
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("Outer.this")
      void closeSuperThenOuter() {
        super.f.a1();
        Outer.this.f.a1();
        Outer.this.f.a2();
        Outer.this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void closePartlySuperThenThis() {
        super.f.a1();
        this.f.a2();
        this.f = new Foo();
      }

      @CreatesMustCallFor("this")
      void closePartlyThisThenSuper() {
        this.f.a1();
        super.f.a2();
        super.f = new Foo();
      }
    }
  }
}
