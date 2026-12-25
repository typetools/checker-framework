// Tests that type argument inference compares the type arguments of enclosing types, and nothing
// else that the type hierarchy ignores.

import java.util.List;
import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.TypeUseLocation;

public class EnclosingTypesInInference {

  interface Sup<T> {}

  interface A<T> extends Sup<T> {}

  interface B<T> extends Sup<T> {}

  static class Outer<O> {
    class In {}
  }

  // The type hierarchy ignores the type arguments of a raw type.

  static class Box<X> {}

  @DefaultQualifier(value = Untainted.class, locations = TypeUseLocation.UPPER_BOUND)
  @SuppressWarnings("rawtypes")
  static <S extends A<@Tainted Box>> S raw() {
    throw new RuntimeException();
  }

  @SuppressWarnings("rawtypes")
  void rawTypeArgument() {
    B<@Tainted Box> x = raw();
  }

  // The type hierarchy ignores the primary annotation of an enclosing type.

  static class NonGenericOuter {
    class In {}
  }

  static <T> List<T> listOf(T t) {
    throw new RuntimeException();
  }

  static <T, S extends A<T>> S make(List<T> t) {
    throw new RuntimeException();
  }

  void primaryAnnotationOfEnclosingType(@Untainted NonGenericOuter o) {
    var x = listOf(o.new In());
    B<NonGenericOuter.In> b = make(x);
  }

  void typeArgumentOfEnclosingType(@Untainted Outer<@Untainted String> o) {
    var x = listOf(o.new In());
    // :: error: [type.arguments.not.inferred]
    B<Outer<@Tainted String>.In> b = make(x);
  }

  // Here, one of the two inner class types mentions an inference variable, so a separate constraint
  // relates the enclosing types.

  static class NonGenericOuterOfGeneric {
    class In<I> {}
  }

  static <X> void useB(B<NonGenericOuterOfGeneric.In<X>> b) {}

  void primaryAnnotationOfEnclosingTypeWithVariable(@Untainted NonGenericOuterOfGeneric o) {
    var x = listOf(o.new In<String>());
    useB(make(x));
  }
}
