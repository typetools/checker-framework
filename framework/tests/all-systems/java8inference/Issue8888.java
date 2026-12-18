// Test case for https://github.com/typetools/checker-framework/issues/8888

import java.util.List;

public class Issue8888 {
  interface I {}

  static <T> T id(T t) {
    return t;
  }

  static <T> T[] identity(T[] a) {
    return a;
  }

  static void take(I[][] a) {}

  I[][] field = new I[][] {identity(new I[0])};

  I[][] toArray(List<I> list) {
    return new I[][] {list.toArray(new I[0])};
  }

  I[][] toArrayWithoutNew(List<I> list) {
    I[][] a = {list.toArray(new I[0])};
    return a;
  }

  I[][] severalInitializers(List<I> a, List<I> b) {
    return new I[][] {a.toArray(new I[0]), b.toArray(new I[0]), identity(new I[0])};
  }

  I[][][] nestedInitializer(List<I> list) {
    return new I[][][] {{list.toArray(new I[0])}};
  }

  I[][] conditional(boolean b, List<I> list) {
    return b ? new I[][] {list.toArray(new I[0])} : new I[0][];
  }

  void argument(List<I> list) {
    take(new I[][] {list.toArray(new I[0])});
  }

  I[][] genericArgument(List<I> list) {
    return new I[][] {id(list.toArray(new I[0]))};
  }
}
