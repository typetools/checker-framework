// Test case for a @MustCallAlias constructor that assigns its parameter to an inherited owning
// field, when the class under construction declares another owning field.  As in
// TwoOwningMCATest.java, closing the parameter would not satisfy the obligation of the other
// field, so the assignment does not satisfy the parameter's must-call-alias obligation.  The
// checker must count the owning fields of the class under construction, not only those of the
// class that declares the assigned field.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class InheritedOwningFieldMCATest {

  @InheritableMustCall("a")
  static class Foo {
    void a() {}
  }

  // Base declares finish2 so that the must-call type of Sub is a subtype of that of Base.
  @InheritableMustCall({"finish1", "finish2"})
  static class Base {
    protected @Owning Foo f1;

    @EnsuresCalledMethods(value = "this.f1", methods = "a")
    void finish1() {
      this.f1.a();
    }

    void finish2() {}
  }

  @InheritableMustCall({"finish1", "finish2"})
  static class Sub extends Base {
    @Owning private final Foo f2 = new Foo();

    @MustCallAlias
    // :: error: mustcallalias.out.of.scope
    Sub(@MustCallAlias Foo g) {
      // The check avoids a required.method.not.called error for an overwritten value of f1.  The
      // checker ignores the thrown RuntimeException, so the diagnostic below comes only from the
      // assignment.
      if (this.f1 != null) {
        throw new RuntimeException();
      }
      this.f1 = g;
    }

    @EnsuresCalledMethods(value = "this.f2", methods = "a")
    void finish2() {
      this.f2.a();
    }
  }

  // A static owning field is not part of an instance of the class, so it does not count as a
  // second owning field, and the assignment satisfies the parameter's must-call-alias obligation.
  @InheritableMustCall({"finish1", "finish2"})
  static class SubWithStaticOwningField extends Base {
    private static final @Owning Foo STATIC_FOO = new Foo();

    @MustCallAlias
    SubWithStaticOwningField(@MustCallAlias Foo g) {
      if (this.f1 != null) {
        throw new RuntimeException();
      }
      this.f1 = g;
    }
  }
}
