// The target type of an array initializer is the component type of the array creation.  The array
// creation takes only the primary qualifiers of its component type from its context; its deeper
// qualifiers are the defaults, even if the context's type has different ones.

import org.checkerframework.checker.nullness.qual.Nullable;

public class ArrayInitializerDeepQualifiers {
  @SuppressWarnings("unchecked")
  static <T> T[] make() {
    return (T[]) new Object[0];
  }

  static <T> T id(T t) {
    return t;
  }

  @Nullable Object[][] field = new Object[][] {make()};

  @Nullable Object[][] returned() {
    return new Object[][] {make()};
  }

  void variable() {
    @Nullable Object[][] a = new Object[][] {make()};
  }

  void assignment() {
    @Nullable Object[][] a;
    a = new Object[][] {make()};
  }

  @Nullable Object[][][] nestedInitializer() {
    return new Object[][][] {{make()}};
  }

  @Nullable Object[][][] nestedArrayCreation() {
    return new Object[][][] {new Object[][] {make()}};
  }

  @Nullable String[][] conditionalInitializer(boolean b) {
    return new String[][] {b ? make() : new String[0]};
  }

  // The type of an array creation that has no element type is the type that its context requires.
  void noElementType(@Nullable Object[] nullableElements) {
    @Nullable Object[][] a = {make()};
    @Nullable Object[][] b = {id(nullableElements)};
  }

  // The primary qualifier of the component type comes from the context.
  Object[] @Nullable [] nullableComponent(Object @Nullable [] nullableArray) {
    return new Object[][] {id(nullableArray)};
  }
}
