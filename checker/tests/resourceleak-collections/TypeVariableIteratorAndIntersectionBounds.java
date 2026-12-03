// A type variable whose bound is an iterator is an iterator, and a type variable whose bound is an
// intersection that includes a collection type is a resource collection.

import java.util.Iterator;
import java.util.List;
import java.util.RandomAccess;
import org.checkerframework.checker.collectionownership.qual.*;

class TypeVariableIteratorAndIntersectionBounds {

  static void iterator(@OwningCollection Iterator<Resource> it) {}

  static <I extends Iterator<Resource>> void iteratorTypeVariable(@OwningCollection I it) {}

  // :: error: unfulfilled.collection.obligations
  static <C extends List<Resource>> void listTypeVariable(@OwningCollection C list) {}

  // :: error: unfulfilled.collection.obligations
  static <C extends List<Resource> & RandomAccess> void intersection(@OwningCollection C list) {}
}
