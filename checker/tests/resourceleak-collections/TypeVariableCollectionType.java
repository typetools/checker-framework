// A variable whose type is a type variable with a resource-collection upper bound, such as `C` in
// `<C extends List<Resource>>`, is a resource collection.

import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class TypeVariableCollectionType {

  // :: error: unfulfilled.collection.obligations
  static <C extends List<Resource>> void neverDisposes(@OwningCollection C xs) {}

  static <C extends List<Resource>> void disposes(@OwningCollection C xs) {
    for (Resource r : xs) {
      r.close();
      r.flush();
    }
  }

  // The bound of `D` is the type variable `C`, whose bound is a resource collection.
  // :: error: unfulfilled.collection.obligations
  static <C extends List<Resource>, D extends C> void chainNeverDisposes(@OwningCollection D xs) {}
}
