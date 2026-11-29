// Test case for issue #8170:  a qualifier on a type argument of an enclosing type, as in
// `Gen<@Nullable String>.Inner`, is not dropped.
// https://github.com/typetools/checker-framework/issues/8170

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class Issue8170 {

  static class Gen<T extends @Nullable Object> {
    class Inner {
      void use(T arg) {}

      T get() {
        throw new AssertionError();
      }
    }

    class GenericInner<U extends @Nullable Object> {
      T get() {
        throw new AssertionError();
      }

      U getU() {
        throw new AssertionError();
      }
    }
  }

  Gen<@Nullable String>.Inner field;

  Issue8170(Gen<@Nullable String>.Inner field) {
    this.field = field;
  }

  void parameter(Gen<@Nullable String>.Inner i, @Nullable String nble) {
    i.use(nble);
    @Nullable String s = i.get();
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  void nonNullTypeArgument(Gen<@NonNull String>.Inner i, @Nullable String nble) {
    // :: error: [argument]
    i.use(nble);
    @NonNull String t = i.get();
  }

  void field() {
    // :: error: [assignment]
    @NonNull String t = field.get();
  }

  void local(Gen<@Nullable String>.Inner i) {
    Gen<@Nullable String>.Inner local = i;
    // :: error: [assignment]
    @NonNull String t = local.get();
  }

  Gen<@Nullable String>.Inner returnType(Gen<@Nullable String>.Inner i) {
    return i;
  }

  void methodReturn(Gen<@Nullable String>.Inner i) {
    // :: error: [assignment]
    @NonNull String t = returnType(i).get();
  }

  void typeArgument(List<Gen<@Nullable String>.Inner> l) {
    // :: error: [assignment]
    @NonNull String t = l.get(0).get();
  }

  void array(Gen<@Nullable String>.Inner[] a) {
    // :: error: [assignment]
    @NonNull String t = a[0].get();
  }

  Gen<@Nullable String>.Inner[] arrayReturnType(Gen<@Nullable String>.Inner[] a) {
    return a;
  }

  void arrayMethodReturn(Gen<@Nullable String>.Inner[] a) {
    // :: error: [assignment]
    @NonNull String t = arrayReturnType(a)[0].get();
  }

  @SuppressWarnings("unchecked")
  void cast(Object o) {
    // :: error: [assignment]
    @NonNull String t = ((Gen<@Nullable String>.Inner) o).get();
  }

  void newInner() {
    Gen<@Nullable String>.Inner i = new Gen<@Nullable String>().new Inner();
    // :: error: [assignment]
    @NonNull String t = i.get();
  }

  void genericInner(Gen<@Nullable String>.GenericInner<@NonNull String> g) {
    // :: error: [assignment]
    @NonNull String t = g.get();
    @NonNull String u = g.getU();
  }

  void annotatedInner(Gen<@Nullable String>.@NonNull Inner i) {
    // :: error: [assignment]
    @NonNull String t = i.get();
  }
}
