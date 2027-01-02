// A class whose extends clause names a member type that the class inherits through that extends
// clause.  Computing the enclosing type of `Sub<T>.Inner` requires the supertypes of `Sub<T>`, and
// thus the extends clause, which contains `Sub<T>.Inner` again.

public class InheritedMemberTypeInExtendsClause {
  static class Super<T> {
    class Inner {}
  }

  static class Sub<T> extends Super<Sub<T>.Inner> {}

  interface I<V> {}

  // The member type is in an implements clause.
  static class ImplementsSub extends Super<String> implements I<ImplementsSub.Inner> {}

  void use(Sub<String>.Inner inner) {}
}
