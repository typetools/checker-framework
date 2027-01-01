// Test case for inferring @Owning for a formal parameter whose declared type is a predicate.  After
// a method is called on such a parameter, the store holds a @CalledMethodsPredicate annotation
// rather than a @CalledMethods annotation.

import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class OwningPredicateParam {
  @InheritableMustCall("a")
  static class Foo {
    void a() {}
  }

  void passOwnership(@CalledMethodsPredicate("true") Foo f) {
    f.a();
  }

  void passOwnershipTest() {
    // :: warning: [required.method.not.called]
    Foo f = new Foo();
    passOwnership(f);
  }
}
