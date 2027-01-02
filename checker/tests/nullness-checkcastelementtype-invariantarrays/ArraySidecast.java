import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvariantArrays, a sidecast between array types must not change the qualifiers of the
// components.
public class ArraySidecast {
  interface Shared<E> {}

  interface A<E> extends Shared<E> {}

  interface B<E> extends Shared<E> {}

  // The result of the cast would permit writing null into an array of non-null components.
  void widenComponent(@NonNull A<String>[] a) {
    // :: warning: [cast.unsafe]
    @Nullable B<String>[] b = (@Nullable B<String>[]) a;
  }

  void narrowComponent(@Nullable A<String>[] a) {
    // :: warning: [cast.unsafe]
    @NonNull B<String>[] b = (@NonNull B<String>[]) a;
  }

  void sameComponent(@NonNull A<String>[] a, @Nullable A<String>[] nullableA) {
    @NonNull B<String>[] b = (@NonNull B<String>[]) a;
    @Nullable B<String>[] b2 = (@Nullable B<String>[]) nullableA;
  }

  void widenNestedComponent(@NonNull A<String>[][] a) {
    // :: warning: [cast.unsafe]
    @Nullable B<String>[][] b = (@Nullable B<String>[][]) a;
    @NonNull B<String>[][] b2 = (@NonNull B<String>[][]) a;
  }

  // T can be instantiated by a non-null type.
  <T extends @Nullable A<String>> void widenTypeVariableComponent(T[] a) {
    // :: warning: [cast.unsafe]
    @Nullable B<String>[] b = (@Nullable B<String>[]) a;
  }
}
