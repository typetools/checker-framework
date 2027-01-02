// A refined type that names a local variable says nothing about a different local variable that has
// the same name.

import java.util.function.Consumer;

public class ReusedVariableName {

  Runnable variableWithInitializer(int[] b, int[] c, int i) {
    {
      final int[] a = b;
      if (i < 0 || i >= a.length) {
        return () -> {};
      }
    }
    final int j = i;
    final int[] a = c;
    // :: error: [array.access.unsafe.high]
    return () -> System.out.println(a[j]);
  }

  Runnable blankFinalVariable(int[] b, int[] c, int i) {
    {
      final int[] a = b;
      if (i < 0 || i >= a.length) {
        return () -> {};
      }
    }
    final int j = i;
    final int[] a;
    a = c;
    // :: error: [array.access.unsafe.high]
    return () -> System.out.println(a[j]);
  }

  Consumer<int[]> lambdaParameter(int[] b, int i) {
    {
      final int[] a = b;
      if (i < 0 || i >= a.length) {
        return z -> {};
      }
    }
    // :: error: [array.access.unsafe.high]
    return (int[] a) -> System.out.println(a[i]);
  }

  void shadowingParameter(int[] a, int i) {
    if (i < 0 || i >= a.length) {
      return;
    }
    class L {
      void go(int[] a) {
        // :: error: [array.access.unsafe.high.range]
        System.out.println(a[i]);
      }
    }
  }

  void patternVariable(int[] b, Object o, int i) {
    {
      final int[] a = b;
      if (i < 0 || i >= a.length) {
        return;
      }
    }
    if (o instanceof int[] a) {
      // :: error: [array.access.unsafe.high]
      System.out.println(a[i]);
    }
  }

  // The fact is about the variable that is used, even though a different variable has the same
  // name.
  void unrelatedVariables(int[] b, int[] c, int i) {
    {
      final int[] a = b;
      if (i >= 0 && i < a.length) {
        final int j = i;
        Runnable r = () -> System.out.println(a[j]);
      }
    }
    {
      final int[] a = c;
      if (i >= 0 && i < a.length) {
        final int j = i;
        Runnable r = () -> System.out.println(a[j]);
      }
    }
  }
}
