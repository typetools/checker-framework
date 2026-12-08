// A type variable whose bound is an iterator is an iterator, and a type variable whose bound is an
// intersection that includes a collection type is a resource collection.

import java.util.Iterator;
import java.util.List;
import java.util.RandomAccess;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.MustCall;

class TypeVariableIteratorAndIntersectionBounds {

  static void iterator(@OwningCollection Iterator<Resource> it) {}

  static <I extends Iterator<Resource>> void iteratorTypeVariable(@OwningCollection I it) {}

  // :: error: unfulfilled.collection.obligations
  static <C extends List<Resource>> void listTypeVariable(@OwningCollection C list) {}

  // :: error: unfulfilled.collection.obligations
  static <C extends List<Resource> & RandomAccess> void intersection(@OwningCollection C list) {}

  static <C extends List<Resource> & Iterator<String>> void iterableAndIterator(
      // :: error: unfulfilled.collection.obligations
      @OwningCollection C list) {}

  // A class with no must-call method of its own.
  static class Token {
    void close() {}
  }

  // The must-call method of the elements comes from the annotation in the bound.
  // :: error: unfulfilled.collection.obligations
  static <C extends List<@MustCall("close") Token>> void annotatedBound(@OwningCollection C list) {}
}
