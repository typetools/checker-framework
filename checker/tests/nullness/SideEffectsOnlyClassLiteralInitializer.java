import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects a fresh array might modify the objects that the array's initializers
// supply, but a class literal supplies a `Class` object, not an object of the literal's operand
// type.
public class SideEffectsOnlyClassLiteralInitializer {

  static class Box {
    @Nullable Object item;
  }

  @SideEffectsOnly("#1")
  static void clearElement(@Nullable Object[] array) {
    array[0] = null;
  }

  void classLiteralInitializer(Box a) {
    if (a.item != null) {
      clearElement(new Object[] {Box.class});
      a.item.toString();
    }
  }

  void objectInitializer(Box a, Box b) {
    if (a.item != null) {
      clearElement(new Object[] {b});
      // :: error: [dereference.of.nullable]
      a.item.toString();
    }
  }
}
