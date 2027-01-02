// Tests of viewpoint-adapting expressions that contain `super`.

import org.checkerframework.checker.index.qual.EnsuresLTLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;

public class ViewpointAdaptSuper {

  static class Base {
    int[] arr = new int[1];
    int[] notHidden = new int[1];
  }

  // This class's field `arr` hides the superclass's.
  static class Child extends Base {
    int[] arr = new int[10];

    void needSuperArr(@LTLengthOf("super.arr") int i) {
      if (i >= 0) {
        super.arr[i] = 0;
      }
    }

    void needSuperNotHidden(@LTLengthOf("super.notHidden") int i) {}

    void hiddenFieldOnOther(Child other, @LTLengthOf("#1.arr") int i) {
      // :: error: [argument]
      other.needSuperArr(i);
    }

    void hiddenFieldOnThis(@LTLengthOf("super.arr") int i) {
      this.needSuperArr(i);
      needSuperArr(i);
    }

    void notHiddenFieldOnOther(Child other, @LTLengthOf("#1.notHidden") int i) {
      other.needSuperNotHidden(i);
    }
  }

  // In a contract of a constructor, `this` and `super` denote the new object.
  static class Constructed {
    @SuppressWarnings("index:contracts.postcondition") // the implementation is not relevant
    @EnsuresLTLengthOf(value = "#1", targetValue = "super")
    Constructed(int i) {}

    @SuppressWarnings("index:contracts.postcondition") // the implementation is not relevant
    @EnsuresLTLengthOf(value = "#1", targetValue = "this")
    Constructed(int i, String s) {}

    @SuppressWarnings("index:contracts.postcondition") // the implementation is not relevant
    @EnsuresLTLengthOf(value = "#1", targetValue = "#2")
    Constructed(int i, int[] a) {}
  }

  static class ConstructorCaller {
    void ensuresSuper(int i) {
      new Constructed(i);
      // :: error: [assignment]
      @LTLengthOf("super") int j = i;
    }

    void ensuresThis(int i) {
      new Constructed(i, "");
      // :: error: [assignment]
      @LTLengthOf("this") int j = i;
    }

    void ensuresArgument(int i, int[] a) {
      new Constructed(i, a);
      @LTLengthOf("a") int j = i;
    }
  }
}
