// Test case for assigning an owning field through a receiver that is a cast.  A cast does not
// change which object the receiver denotes, but a cast to a subclass shows that the object is an
// instance of the subclass.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class CastReceiverFieldAssignment {

  @InheritableMustCall("a")
  static class Foo {
    void a() {}

    @CreatesMustCallFor("this")
    Foo resetAndReturn() {
      return new Foo();
    }
  }

  // The object that a constructor of Base constructs can be an instance of Sub, which has two
  // owning fields.  Closing the parameter would not satisfy the obligation of Sub's other owning
  // field, so the assignment does not satisfy the parameter's must-call-alias obligation.
  @InheritableMustCall({"finish1", "finish2"})
  static class Base {
    protected @Owning Foo f1;

    Base() {}

    @MustCallAlias
    // :: error: (mustcallalias.out.of.scope)
    Base(@MustCallAlias Foo g) {
      // :: error: (required.method.not.called)
      ((Sub) this).f2 = g;
    }

    // A cast to a type variable shows that the object is an instance of the variable's bound.
    @SuppressWarnings("unchecked")
    @MustCallAlias
    // :: error: (mustcallalias.out.of.scope)
    <T extends Sub, U extends T> Base(@MustCallAlias Foo g, U unused) {
      // :: error: (required.method.not.called)
      ((U) this).f1 = g;
    }

    @EnsuresCalledMethods(value = "this.f1", methods = "a")
    void finish1() {
      this.f1.a();
    }

    void finish2() {}
  }

  @InheritableMustCall({"finish1", "finish2"})
  static class Sub extends Base {
    protected @Owning Foo f2;

    @EnsuresCalledMethods(value = "this.f2", methods = "a")
    void finish2() {
      this.f2.a();
    }
  }

  @InheritableMustCall("b")
  static class FooField {
    private @Owning Foo owningFoo;

    @EnsuresCalledMethods(value = "this.owningFoo", methods = "a")
    void b() {
      this.owningFoo.a();
    }

    @CreatesMustCallFor("this")
    void resetFieldInRhs() {
      this.owningFoo.a();
      // The RHS resets the old value of the field, which the assignment then overwrites.
      // :: error: (required.method.not.called)
      ((FooField) this).owningFoo = this.owningFoo.resetAndReturn();
    }

    @CreatesMustCallFor("this")
    void resetFieldInRhsWithoutCast() {
      this.owningFoo.a();
      // :: error: (required.method.not.called)
      this.owningFoo = this.owningFoo.resetAndReturn();
    }

    @CreatesMustCallFor("this")
    void replaceField() {
      this.owningFoo.a();
      ((FooField) this).owningFoo = new Foo();
    }
  }

  static class FooFieldHolder {
    final FooField g;

    FooFieldHolder(FooField g) {
      this.g = g;
    }

    void clearThroughNestedCasts() {
      this.g.owningFoo.a();
      ((FooField) ((FooFieldHolder) this).g).owningFoo = null;
    }

    void clearThroughNestedCastsWithoutClosing() {
      // :: error: (required.method.not.called)
      ((FooField) ((FooFieldHolder) this).g).owningFoo = null;
    }
  }

  // A field of a local variable whose obligation the method tracks needs no @CreatesMustCallFor
  // annotation on the method, even if the receiver is a cast.
  void assignFieldOfTrackedLocal() {
    FooField fooField = new FooField();
    if (fooField.owningFoo == null) {
      ((FooField) fooField).owningFoo = new Foo();
    }
    fooField.b();
  }
}
