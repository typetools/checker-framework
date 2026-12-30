// The bound of a type parameter of a class can be an inner class that the class inherits.  The
// enclosing type of the bound has the qualifiers written on the type arguments of the prefix.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class InheritedInnerInTypeParameterBound {

  static class Super<T extends @Nullable Object> {
    class Inner {
      T get() {
        throw new AssertionError();
      }
    }
  }

  static class NullableSub<
          S extends @Nullable Object, U extends NullableSub<@Nullable String, U>.Inner>
      extends Super<S> {
    void use(U u) {
      // :: error: [assignment]
      @NonNull String s = u.get();
    }
  }

  static class NonNullSub<
          S extends @Nullable Object, U extends NonNullSub<@NonNull String, U>.Inner>
      extends Super<S> {
    void use(U u) {
      @NonNull String s = u.get();
    }
  }

  static class Middle<M extends @Nullable Object> extends Super<M> {}

  // `Inner` is a member of the superclass of the superclass.
  static class IndirectSub<
          S extends @Nullable Object, U extends IndirectSub<@Nullable String, U>.Inner>
      extends Middle<S> {
    void use(U u) {
      // :: error: [assignment]
      @NonNull String s = u.get();
    }
  }

  // The qualifier is written in the extends clause rather than in the bound.
  // TODO: The type.argument error is a false positive.  The bound of U is obtained from javac's
  // element annotations, which describe the prefix `ClauseSub<@NonNull String, U>`.  The Checker
  // Framework applies them to the enclosing type, yielding `Super<@NonNull String>` rather than
  // `Super<@Nullable String>`.
  // :: error: [type.argument]
  static class ClauseSub<S extends @Nullable Object, U extends ClauseSub<@NonNull String, U>.Inner>
      extends Super<@Nullable S> {
    void use(U u) {
      // :: error: [assignment]
      @NonNull String s = u.get();
    }
  }
}
