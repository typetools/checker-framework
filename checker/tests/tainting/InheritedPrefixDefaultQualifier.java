// A `@DefaultQualifier` applies to an unwritten qualifier in the prefix of an annotated member type
// when the validator checks the prefix against the bounds of the class that it names.  In
// `Child<String>.@Untainted Inner`, `Inner` is a member of `Parent`, a superclass of `Child`.
//
// When a parameter's type writes a qualifier on the type argument of `Child`, the type path that
// javac records for the qualifier leads to that type argument.  The Checker Framework applies the
// path to the type of the parameter element, `Parent.Inner`, in which the path leads nowhere, so
// the Checker Framework issues an "invalid.annotation.location.bytecode" warning.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.DefaultQualifier;

public class InheritedPrefixDefaultQualifier {

  static class Parent {
    class Inner {}
  }

  static class Child<T extends @Untainted Object> extends Parent {}

  @DefaultQualifier(Untainted.class)
  interface UntaintedDefault {

    void annotated(Child<String>.@Untainted Inner i);

    void unannotated(Child<String>.Inner i);

    // :: warning: [invalid.annotation.location.bytecode]
    void written(Child<@Untainted String>.@Untainted Inner i);

    // :: error: [type.argument] :: warning: [invalid.annotation.location.bytecode]
    void bad(Child<@Tainted String>.@Untainted Inner i);
  }

  @DefaultQualifier(Untainted.class)
  void methodDefault(Child<String>.@Untainted Inner i) {}

  // :: warning: [invalid.annotation.location.bytecode]
  void written(Child<@Untainted String>.@Untainted Inner i) {}

  // Outside the scope of a `@DefaultQualifier`, the default qualifier is @Tainted.
  // :: error: [type.argument]
  void bad(Child<String>.@Untainted Inner i) {}
}
