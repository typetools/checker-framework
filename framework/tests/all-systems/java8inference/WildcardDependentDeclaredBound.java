// Test case for the containment constraint `? <= ? extends T'` where the declared bound of the
// corresponding type parameter mentions another type parameter, whose type argument is an inference
// variable.

import java.util.List;

public class WildcardDependentDeclaredBound {

  static class Box<A, B extends A> {}

  static class ListBox<A, B extends List<A>> {}

  static <X> List<Box<X, ?>> listOfBox(X x) {
    throw new AssertionError();
  }

  static <X> List<Box<X, ? super X>> listOfSuperBox(X x) {
    throw new AssertionError();
  }

  static <X> List<ListBox<X, ?>> listOfListBox(X x) {
    throw new AssertionError();
  }

  static <A, U extends A> void consumeBoxes(List<? extends Box<A, ? extends U>> list) {}

  static <A, U> void consumeListBoxes(List<? extends ListBox<A, ? extends U>> list) {}

  static void test(String s) {
    consumeBoxes(listOfBox(s));
    consumeBoxes(listOfSuperBox(s));
    consumeListBoxes(listOfListBox(s));
  }
}
