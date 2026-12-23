// Test case for https://github.com/typetools/checker-framework/issues/8888
// The target type of an array initializer is the component type of the array creation.  If the
// context of the array creation requires an array type, that type determines the component type,
// without the types of the initializers.

import java.util.List;

public class ArrayInitializerTargetType {
  interface I {}

  static <T> T id(T t) {
    return t;
  }

  I[][] field = new I[][] {id(new I[0])};

  I[][] returned(List<I> list) {
    return new I[][] {list.toArray(new I[0])};
  }

  I[][] variable(List<I> list) {
    I[][] a = {list.toArray(new I[0])};
    return a;
  }

  I[][] assignment(List<I> list) {
    I[][] a;
    a = new I[][] {list.toArray(new I[0])};
    return a;
  }

  I[][][] nestedInitializer(List<I> list) {
    return new I[][][] {{list.toArray(new I[0])}};
  }

  I[][] genericArgument(List<I> list) {
    return new I[][] {id(list.toArray(new I[0]))};
  }

  I[][] parenthesized(List<I> list) {
    return new I[][] {(list.toArray(new I[0]))};
  }

  I[][] conditionalInitializer(boolean b, List<I> list) {
    return new I[][] {b ? list.toArray(new I[0]) : new I[0]};
  }

  I[][] cast(List<I> list) {
    return new I[][] {(I[]) list.toArray(new I[0])};
  }
}
