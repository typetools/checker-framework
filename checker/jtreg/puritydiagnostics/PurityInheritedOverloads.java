import org.checkerframework.dataflow.qual.SideEffectFree;

/**
 * A class that inherits two impure overloads yields one error for each. The errors are at the same
 * tree, so their messages must differ, or else only the first would be issued.
 *
 * <p>The directory tests cannot detect a missing error, because the test framework does not
 * distinguish two diagnostics that have the same line and message key.
 */
public class PurityInheritedOverloads {

  interface Safe {
    @SideEffectFree
    int get(int i);

    @SideEffectFree
    int get(String s);
  }

  static class Base {
    int count;

    public int get(int i) {
      return count++;
    }

    public int get(String s) {
      return count++;
    }
  }

  static class Impl extends Base implements Safe {}
}
