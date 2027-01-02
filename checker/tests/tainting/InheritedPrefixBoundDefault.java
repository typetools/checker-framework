// A default for a bound applies to an unwritten qualifier in the prefix of a member type that is
// within a bound.  In `? extends Child<String>.Inner`, `Inner` is a member of `Parent`, a
// superclass of `Child`, so the validator checks the prefix `Child<String>` separately from the
// wildcard.

import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;

public class InheritedPrefixBoundDefault {

  static class Parent {
    class Inner {}
  }

  static class Child<T extends @Untainted Object> extends Parent {}

  @DefaultQualifier(value = Untainted.class, locations = TypeUseLocation.UPPER_BOUND)
  static class UntaintedUpperBound {

    List<? extends Child<String>.Inner> unwritten;

    List<? extends Child<@Untainted String>.Inner> untainted;

    // :: error: [type.argument]
    List<? extends Child<@Tainted String>.Inner> tainted;

    List<? extends List<Child<String>.Inner>> nested;

    // The prefix is not within a bound.
    // :: error: [type.argument]
    Child<String>.Inner notInBound;

    // The prefix is not within a bound.
    // :: error: [type.argument]
    List<Child<String>.Inner> typeArgument;

    static class TypeParameterBound<T extends Child<String>.Inner> {}
  }

  // The default qualifier for an upper bound is @Tainted.
  // :: error: [type.argument]
  List<? extends Child<String>.Inner> extendsBound;

  // The default qualifier for a lower bound is @Untainted.
  List<? super Child<String>.Inner> superBound;
}
