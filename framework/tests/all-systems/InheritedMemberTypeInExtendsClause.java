// A class whose extends clause names a member type that the class inherits through that extends
// clause.  Computing the enclosing type of `Sub<T>.Inner` requires the supertypes of `Sub<T>`, and
// thus the extends clause, which contains `Sub<T>.Inner` again.

public class InheritedMemberTypeInExtendsClause {
  static class Super<T> {
    class Inner {}

    class GenericInner<U> {}
  }

  static class Sub<T> extends Super<Sub<T>.Inner> {}

  static class GenericSub<T> extends Super<GenericSub<T>.GenericInner<T>> {}

  interface I<V> {}

  // The member type is in an implements clause.
  static class ImplementsSub extends Super<String> implements I<ImplementsSub.Inner> {}

  void use(Sub<String>.Inner inner, GenericSub<String>.GenericInner<Integer> genericInner) {}
}
