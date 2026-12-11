import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.OwningCollection;
import org.checkerframework.checker.collectionownership.qual.OwningCollectionWithoutObligation;

/*
 * A method that takes ownership of a collection parameter can insert into it and then throw an
 * exception. The method is responsible for the collection's elements only if it returns normally,
 * so on the exceptional path, the caller is responsible for every element, including the ones that
 * the method inserted, even if the collection had no obligation before the call.
 */
class OwningCollectionParameterThrows {

  static void mayFail() throws IOException {}

  static void dispose(@OwningCollection List<Resource> list) {
    for (Resource r : list) {
      r.flush();
      r.close();
    }
  }

  /*
   * The callee is not responsible for the inserted element on the exceptional exit: no error.
   */
  static void fill(@OwningCollection List<Resource> list) throws IOException {
    list.add(new Resource());
    mayFail();
    dispose(list);
  }

  /*
   * Likewise for an @OwningCollectionWithoutObligation parameter: no error.
   */
  static void fillWithoutObligation(@OwningCollectionWithoutObligation List<Resource> list)
      throws IOException {
    list.add(new Resource());
    mayFail();
    dispose(list);
  }

  /*
   * fill() can insert an element and then throw, and the caller discards the collection.
   */
  void callerDiscardsOnException() {
    List<Resource> list = new ArrayList<>();
    try {
      // :: error: (unfulfilled.collection.obligations)
      fill(list);
    } catch (IOException e) {
      return;
    }
  }

  /*
   * Likewise for an @OwningCollectionWithoutObligation parameter.
   */
  void callerDiscardsOnExceptionWithoutObligation() {
    List<Resource> list = new ArrayList<>();
    try {
      // :: error: (unfulfilled.collection.obligations)
      fillWithoutObligation(list);
    } catch (IOException e) {
      return;
    }
  }

  /*
   * The exception propagates, and the collection goes out of scope with the inserted element.
   */
  void callerPropagates() throws IOException {
    List<Resource> list = new ArrayList<>();
    // :: error: (unfulfilled.collection.obligations)
    fill(list);
  }

  /*
   * The caller disposes of the collection on the exceptional path: no error.
   */
  void callerDisposesOnException() {
    List<Resource> list = new ArrayList<>();
    try {
      fill(list);
    } catch (IOException e) {
      dispose(list);
    }
  }

  /*
   * A disposal loop in the handler also disposes of the collection: no error.
   */
  void callerDisposalLoopOnException() {
    List<Resource> list = new ArrayList<>();
    try {
      fill(list);
    } catch (IOException e) {
      for (Resource r : list) {
        r.flush();
        r.close();
      }
    }
  }

  /*
   * The caller passes on its own @OwningCollection parameter.  Its caller is responsible for the
   * elements if this method throws: no error.
   */
  static void forward(@OwningCollection List<Resource> list) throws IOException {
    fill(list);
  }

  /*
   * Likewise for an @OwningCollectionWithoutObligation parameter: no error.
   */
  static void forwardWithoutObligation(@OwningCollectionWithoutObligation List<Resource> list)
      throws IOException {
    fillWithoutObligation(list);
  }
}
