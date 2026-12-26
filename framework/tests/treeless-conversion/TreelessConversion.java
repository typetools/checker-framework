import org.checkerframework.framework.testchecker.treelessconversion.qual.TCBottom;

// The TreelessConversion Checker also analyzes each boxing or unboxing conversion below as a call
// without a tree, with an empty store, and crashes if that call's value differs from the
// conversion's value.
public class TreelessConversion {
  void boxing(@TCBottom int i) {
    Integer x = i;
    @TCBottom Integer y = x;
  }

  void unboxing(@TCBottom Integer i) {
    int x = i;
    @TCBottom int y = x;
  }

  void unboxingTop(Integer i) {
    int x = i;
    // :: error: (assignment)
    @TCBottom int y = x;
  }

  void enhancedFor(@TCBottom int[] a, @TCBottom Integer[] b) {
    for (Integer x : a) {
      @TCBottom Integer y = x;
    }
    for (int x : b) {
      @TCBottom int y = x;
    }
  }
}
