// A `@DefaultQualifier` applies to an unwritten qualifier in the prefix of a member type when the
// prefix is itself a member select.  In `Child<String>.Middle.Inner`, `Inner` is a member of
// `Parent`, a superclass of `Middle`, so the validator checks the prefix `Child<String>.Middle`
// separately.  The default qualifier for `String` comes from the scope in which the prefix is
// written, not from the scope of the declaration of `Middle`.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.DefaultQualifier;

public class MemberSelectPrefixDefaultQualifier {

  static class Parent {
    class Inner {}
  }

  static class Child<T extends @Untainted Object> {
    class Middle extends Parent {}
  }

  @DefaultQualifier(Untainted.class)
  static class UntaintedChild<T extends @Untainted Object> {
    static class UntaintedParent {
      class Inner {}
    }

    class Middle extends UntaintedParent {}
  }

  @DefaultQualifier(Untainted.class)
  static class UntaintedDefault {

    Child<String>.Middle.Inner unwritten;

    Child<@Untainted String>.Middle.Inner untainted;

    // :: error: [type.argument]
    Child<@Tainted String>.Middle.Inner tainted;
  }

  // Outside the scope of a `@DefaultQualifier`, the default qualifier is @Tainted.
  // :: error: [type.argument]
  Child<String>.Middle.Inner unwritten;

  // The `@DefaultQualifier` on the declaration of `UntaintedChild` does not apply to a use of it.
  // :: error: [type.argument]
  UntaintedChild<String>.Middle.Inner declarationDefault;
}
