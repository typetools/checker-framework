import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.CreatesMustCallFor;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.nullness.qual.Nullable;

/*
 * Tests the check for growing an owning collection where control cannot reach a method exit, as
 * inside an infinite loop.
 */
class InfiniteLoopGrowingCollection {

  @InheritableMustCall("close")
  static class LoopResource implements Closeable {
    @Override
    public void close() {}
  }

  @Nullable LoopResource maybeAccept() {
    return null;
  }

  /*
   * Adding a resource to the collection inside an infinite loop should report that the
   * obligation can never be enforced at a method exit.
   */
  void serverLoop() {
    @OwningCollection List<LoopResource> resources = new ArrayList<>();
    while (true) {
      LoopResource resource = maybeAccept();
      if (resource != null) {
        // :: error: collection.obligation.never.enforced
        resources.add(resource);
      }
    }
  }

  /*
   * Each iteration declares a new collection and disposes of its elements, so the obligation is
   * fulfilled in each iteration.
   */
  void freshCollectionPerIteration() {
    while (true) {
      List<LoopResource> resources = new ArrayList<>();
      resources.add(new LoopResource());
      for (LoopResource resource : resources) {
        resource.close();
      }
    }
  }

  /*
   * Each iteration declares a new collection but does not dispose of its elements.  The checker
   * reports the leak when the variable goes out of scope at the end of the iteration.
   */
  void freshCollectionPerIterationNotDisposed() {
    while (true) {
      List<LoopResource> resources = new ArrayList<>();
      // :: error: unfulfilled.collection.obligations
      resources.add(new LoopResource());
    }
  }

  /*
   * Each iteration of the outer loop declares a new collection, but the inner loop never exits, so
   * the variable never goes out of scope while its collection grows.
   */
  void freshCollectionGrowsInInnerInfiniteLoop() {
    while (true) {
      List<LoopResource> resources = new ArrayList<>();
      while (true) {
        // :: error: collection.obligation.never.enforced
        resources.add(new LoopResource());
      }
    }
  }

  /*
   * Like freshCollectionGrowsInInnerInfiniteLoop, but the insertion precedes the inner infinite
   * loop.
   */
  void freshCollectionBeforeInnerInfiniteLoop() {
    while (true) {
      List<LoopResource> resources = new ArrayList<>();
      // :: error: collection.obligation.never.enforced
      resources.add(new LoopResource());
      while (true) {}
    }
  }

  /*
   * A variable declared in the header of a `for` loop is declared once, so its collection grows
   * across iterations.
   */
  void collectionDeclaredInForHeader() {
    for (List<LoopResource> resources = new ArrayList<>(); ; ) {
      // :: error: collection.obligation.never.enforced
      resources.add(new LoopResource());
    }
  }

  @CreatesMustCallFor("#1")
  static void refill(List<LoopResource> resources) {}

  /*
   * A @CreatesMustCallFor method whose target is the collection can insert into it, so calling it
   * inside an infinite loop is reported too.
   */
  void refillLoop() {
    List<LoopResource> resources = new ArrayList<>();
    while (true) {
      // :: error: collection.obligation.never.enforced
      refill(resources);
    }
  }

  /*
   * The method never returns normally, but the obligation reaches the exceptional exit, where it is
   * checked.  The loop disposes of every element first, so there is no error.
   */
  void disposeThenThrow() throws IOException {
    List<LoopResource> resources = new ArrayList<>();
    resources.add(new LoopResource());
    for (LoopResource resource : resources) {
      resource.close();
    }
    throw new IOException();
  }

  // Like disposeThenThrow, but a `while` loop drains the collection.
  void drainThenThrow() throws IOException {
    Queue<LoopResource> queue = new ArrayDeque<>();
    queue.add(new LoopResource());
    while (!queue.isEmpty()) {
      LoopResource resource = queue.poll();
      if (resource != null) {
        resource.close();
      }
    }
    throw new IOException();
  }
}
