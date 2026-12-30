// Test case for assigning a @MustCallAlias constructor parameter to a static owning field.  The
// static field is not part of the constructed object, so closing the object need not close the
// parameter, and the assignment does not satisfy the parameter's must-call-alias obligation.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class StaticOwningFieldMustCallAlias {

  @InheritableMustCall("a")
  static class Foo {
    void a() {}
  }

  @InheritableMustCall("finish")
  static class InstanceAndStatic {

    @Owning private final Foo f1 = new Foo();

    private static @Owning Foo shared;

    @MustCallAlias
    // :: error: mustcallalias.out.of.scope
    InstanceAndStatic(@MustCallAlias Foo p) {
      // The Must Call Checker treats the @MustCallAlias parameter as @PolyMustCall, which is not
      // assignable to the field.
      // :: error: assignment
      shared = p;
    }

    @EnsuresCalledMethods(value = "this.f1", methods = "a")
    void finish() {
      this.f1.a();
    }
  }

  @InheritableMustCall("finish")
  static class OnlyStatic {

    private static @Owning Foo shared;

    @MustCallAlias
    // :: error: mustcallalias.out.of.scope
    OnlyStatic(@MustCallAlias Foo p) {
      // :: error: assignment
      shared = p;
    }

    void finish() {}
  }

  @InheritableMustCall("finish")
  static class InstanceOnly {

    @Owning private final Foo f1;

    private static @Owning Foo shared;

    // Assigning the parameter to the only owning instance field satisfies the obligation.
    @MustCallAlias InstanceOnly(@MustCallAlias Foo p) {
      this.f1 = p;
    }

    @EnsuresCalledMethods(value = "this.f1", methods = "a")
    void finish() {
      this.f1.a();
    }
  }
}
