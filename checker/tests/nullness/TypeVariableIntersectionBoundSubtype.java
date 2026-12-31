// The upper bound of a type variable is an intersection type, and the type variable is compared to
// an interface.  The comparison includes the type arguments, not only the primary qualifiers.

import java.util.HashMap;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class TypeVariableIntersectionBoundSubtype {

  <E extends Map<@Nullable String, String> & Runnable> void interfaceBound(E e) {
    Map<@Nullable String, String> m1 = e;
    Map<? extends @Nullable String, String> m2 = e;
    // :: error: [assignment]
    Map<@NonNull String, String> m3 = e;
    // :: error: [assignment]
    Map<? extends @NonNull String, String> m4 = e;
    Runnable r = e;
  }

  <E extends Runnable & Map<@Nullable String, String>> void secondBound(E e) {
    Map<@Nullable String, String> m1 = e;
    // :: error: [assignment]
    Map<@NonNull String, String> m2 = e;
  }

  // The supertype is an interface that a bound of the intersection type implements.

  <E extends HashMap<@Nullable String, String> & Runnable> void classBound(E e) {
    Map<@Nullable String, String> m1 = e;
    // :: error: [assignment]
    Map<@NonNull String, String> m2 = e;
  }

  // The bound of the type variable is another type variable, whose bound is an intersection type.

  <D extends Map<@Nullable String, String> & Runnable, E extends D> void typeVariableBound(E e) {
    Map<@Nullable String, String> m1 = e;
    // :: error: [assignment]
    Map<@NonNull String, String> m2 = e;
  }

  // Two bounds are subtypes of the supertype.

  interface View<T extends @Nullable Object> {}

  interface SubView1<T extends @Nullable Object> extends View<T> {}

  interface SubView2<T extends @Nullable Object> extends View<T> {}

  <E extends SubView1<@Nullable String> & SubView2<@Nullable String>> void twoBounds(E e) {
    View<@Nullable String> v1 = e;
    // :: error: [assignment]
    View<@NonNull String> v2 = e;
  }

  // The intersection type refers to the type variable.

  <E extends Comparable<E> & View<@Nullable String>> void recursiveBound(E e) {
    Comparable<E> c = e;
    View<@Nullable String> v1 = e;
    // :: error: [assignment]
    View<@NonNull String> v2 = e;
  }

  // Capture conversion yields a type variable whose upper bound is an intersection type.

  static class Box<T extends View<@Nullable String>> {
    T value;

    Box(T value) {
      this.value = value;
    }
  }

  void captured(Box<? extends Runnable> box) {
    Runnable r = box.value;
    View<@Nullable String> v1 = box.value;
    // :: error: [assignment]
    View<@NonNull String> v2 = box.value;
  }
}
