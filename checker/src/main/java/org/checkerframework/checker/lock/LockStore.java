package org.checkerframework.checker.lock;

import java.util.ArrayList;
import java.util.function.BinaryOperator;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.visualize.CFGVisualizer;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.IteratedCollectionElement;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;

/**
 * The Lock Store behaves like CFAbstractStore but requires the ability to insert exact annotations.
 * This is because we want to be able to insert @LockPossiblyHeld to replace @LockHeld, which
 * normally is not possible in CFAbstractStore since @LockHeld is more specific.
 */
public class LockStore extends CFAbstractStore<CFValue, LockStore> {

  /**
   * If true, indicates that the store refers to a point in the code inside a constructor or
   * initializer. This is useful because constructors and initializers are special with regard to
   * the set of locks that is considered to be held. For example, 'this' is considered to be held
   * inside a constructor.
   */
  protected boolean inConstructorOrInitializer = false;

  private final LockAnnotatedTypeFactory atypeFactory;

  public LockStore(LockAnalysis analysis, boolean sequentialSemantics) {
    super(analysis, sequentialSemantics);
    this.atypeFactory = (LockAnnotatedTypeFactory) analysis.getTypeFactory();
  }

  /** Copy constructor. */
  public LockStore(LockAnalysis analysis, CFAbstractStore<CFValue, LockStore> other) {
    super(other);
    this.inConstructorOrInitializer = ((LockStore) other).inConstructorOrInitializer;
    this.atypeFactory = ((LockStore) other).atypeFactory;
  }

  @Override
  public LockStore leastUpperBound(LockStore other) {
    LockStore newStore = super.leastUpperBound(other);

    // Least upper bound of a boolean
    newStore.inConstructorOrInitializer =
        this.inConstructorOrInitializer && other.inConstructorOrInitializer;

    return newStore;
  }

  /*
   * Insert an annotation exactly, without regard to whether an annotation was already present.
   * This is only done for @LockPossiblyHeld. This is not sound for other type qualifiers.
   */
  public void insertLockPossiblyHeld(JavaExpression je) {
    if (je.containsUnknown()) {
      // Expressions containing unknown expressions are not stored.
      return;
    }
    if (je instanceof LocalVariable localVar) {
      CFValue current = localVariableValues.get(localVar);
      CFValue value = changeLockAnnoToTop(je, current);
      if (value != null) {
        localVariableValues.put(localVar, value);
      }
    } else if (je instanceof IteratedCollectionElement collectionElt) {
      CFValue current = iteratedCollectionElements.get(collectionElt);
      CFValue value = changeLockAnnoToTop(je, current);
      if (value != null) {
        iteratedCollectionElements.put(collectionElt, value);
      }
    } else if (je instanceof FieldAccess fieldAcc) {
      CFValue current = fieldValues.get(fieldAcc);
      CFValue value = changeLockAnnoToTop(je, current);
      if (value != null) {
        fieldValues.put(fieldAcc, value);
      }
    } else if (je instanceof MethodCall method) {
      CFValue current = methodCallExpressions.get(method);
      CFValue value = changeLockAnnoToTop(je, current);
      if (value != null) {
        methodCallExpressions.put(method, value);
      }
    } else if (je instanceof ArrayAccess arrayAccess) {
      CFValue current = arrayValues.get(arrayAccess);
      CFValue value = changeLockAnnoToTop(je, current);
      if (value != null) {
        arrayValues.put(arrayAccess, value);
      }
    } else if (je instanceof ThisReference) {
      thisValue = changeLockAnnoToTop(je, thisValue);
    } else if (je instanceof ClassName className) {
      CFValue current = classValues.get(className);
      CFValue value = changeLockAnnoToTop(je, current);
      if (value != null) {
        classValues.put(className, value);
      }
    } else {
      // No other types of expressions need to be stored.
    }
  }

  /**
   * Makes a new CFValue with the same annotations as currentValue except that the annotation in the
   * LockPossiblyHeld hierarchy is set to LockPossiblyHeld. If currentValue is null, then a new
   * value is created where the annotation set is LockPossiblyHeld and GuardedByUnknown.
   *
   * @param je the expression whose value is currentValue
   * @param currentValue a value, or null if the store has no value for {@code je}
   * @return a value whose annotation in the LockPossiblyHeld hierarchy is LockPossiblyHeld, or null
   *     if {@code currentValue} is non-null and has no annotation in the GuardedBy hierarchy
   */
  private @Nullable CFValue changeLockAnnoToTop(JavaExpression je, @Nullable CFValue currentValue) {
    if (currentValue == null) {
      AnnotationMirrorSet set = new AnnotationMirrorSet();
      set.add(atypeFactory.GUARDEDBYUNKNOWN);
      set.add(atypeFactory.LOCKPOSSIBLYHELD);
      return analysis.createAbstractValue(set, je.getType());
    }
    return changeLockAnnoToTop(currentValue);
  }

  /**
   * Returns a new CFValue with the same annotations as currentValue except that the annotation in
   * the LockPossiblyHeld hierarchy is set to LockPossiblyHeld.
   *
   * @param currentValue a value
   * @return a copy of {@code currentValue} whose annotation in the LockPossiblyHeld hierarchy is
   *     LockPossiblyHeld, or null if {@code currentValue} has no annotation in the GuardedBy
   *     hierarchy
   */
  /*package-private*/ @Nullable CFValue changeLockAnnoToTop(CFValue currentValue) {
    QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();
    AnnotationMirrorSet currentSet = currentValue.getAnnotations();
    AnnotationMirror gb =
        qualHierarchy.findAnnotationInHierarchy(currentSet, atypeFactory.GUARDEDBYUNKNOWN);
    AnnotationMirrorSet newSet = new AnnotationMirrorSet();
    newSet.add(atypeFactory.LOCKPOSSIBLYHELD);
    if (gb != null) {
      newSet.add(gb);
    }
    return analysis.createAbstractValue(newSet, currentValue.getUnderlyingType());
  }

  public void setInConstructorOrInitializer() {
    inConstructorOrInitializer = true;
  }

  @Override
  public @Nullable CFValue getValue(JavaExpression expr) {

    if (inConstructorOrInitializer) {
      // 'this' is automatically considered as being held in a constructor or initializer.
      // The class name, however, is not.
      if (expr instanceof ThisReference) {
        initializeThisValue(atypeFactory.LOCKHELD, expr.getType());
      } else if (expr instanceof FieldAccess fieldAcc) {
        if (!fieldAcc.isStatic() && fieldAcc.getReceiver() instanceof ThisReference) {
          insertValue(fieldAcc.getReceiver(), atypeFactory.LOCKHELD);
        }
      }
    }

    return super.getValue(expr);
  }

  @Override
  protected String internalVisualize(CFGVisualizer<CFValue, LockStore, ?> viz) {
    return viz.visualizeStoreKeyVal("inConstructorOrInitializer", inConstructorOrInitializer)
        + viz.getSeparator()
        + super.internalVisualize(viz);
  }

  @Override
  public void updateForMethodCall(MethodInvocationNode n, @Nullable CFValue val) {
    super.updateForMethodCall(n, val);
    ExecutableElement method = n.getTarget().getMethod();
    // The following behavior is similar to setting the sideEffectsUnrefineAliases field of
    // LockAnnotatedTypeFactory, but it affects only the LockPossiblyHeld type hierarchy (not
    // the @GuardedBy hierarchy), so it cannot use that logic.
    if (!atypeFactory.isSideEffectFree(method)) {
      changeLockAnnosToTopAfterSideEffect();
    }
  }

  @Override
  public void updateForDeferredExecution() {
    super.updateForDeferredExecution();
    changeLockAnnosToTopAfterSideEffect();
    // A method call cannot release a class's intrinsic lock that its caller holds, so
    // `changeLockAnnosToTopAfterSideEffect` does not change `classValues`.  Deferred code, however,
    // can run after the enclosing code releases the lock.
    classValues.clear();
    // The deferred code might not be in a constructor or initializer, even if the enclosing code
    // is.
    inConstructorOrInitializer = false;
  }

  /**
   * Changes the LockPossiblyHeld annotation of each stored value to top, because code that is not
   * side-effect-free might lock or unlock any lock. The annotation in the GuardedBy hierarchy is
   * not changed. Call this method after the superclass has removed the values that such code might
   * change.
   */
  private void changeLockAnnosToTopAfterSideEffect() {
    // After the superclass has handled a side effect, only final fields are left in fieldValues.
    // For the LockPossiblyHeld hierarchy, even a final field might be locked or unlocked by a
    // side-effecting method.  So, final fields must be set to @LockPossiblyHeld, but the
    // annotation in the GuardedBy hierarchy should not be changed.
    for (FieldAccess field : new ArrayList<>(fieldValues.keySet())) {
      CFValue newValue = changeLockAnnoToTop(field, fieldValues.get(field));
      if (newValue != null) {
        fieldValues.put(field, newValue);
      } else {
        fieldValues.remove(field);
      }
    }

    // Local variables and iterated collection elements could also be unlocked via an alias
    for (LocalVariable var : new ArrayList<>(localVariableValues.keySet())) {
      CFValue newValue = changeLockAnnoToTop(var, localVariableValues.get(var));
      if (newValue != null) {
        localVariableValues.put(var, newValue);
      }
    }
    for (IteratedCollectionElement ice : new ArrayList<>(iteratedCollectionElements.keySet())) {
      CFValue newValue = changeLockAnnoToTop(ice, iteratedCollectionElements.get(ice));
      if (newValue != null) {
        iteratedCollectionElements.put(ice, newValue);
      }
    }

    // The superclass keeps the stored values of some method calls, such as a call whose receiver
    // and arguments no other code can modify (for example, a static @Pure method with no
    // arguments).  The lock that such a call returns might have been locked or unlocked by the
    // side effect, so set it to @LockPossiblyHeld without changing its GuardedBy annotation.
    for (MethodCall mc : new ArrayList<>(methodCallExpressions.keySet())) {
      CFValue newValue = changeLockAnnoToTop(mc, methodCallExpressions.get(mc));
      if (newValue != null) {
        methodCallExpressions.put(mc, newValue);
      }
    }

    if (thisValue != null) {
      thisValue = changeLockAnnoToTop(thisValue);
    }
  }

  boolean hasLockHeld(CFValue value) {
    return AnnotationUtils.containsSame(value.getAnnotations(), atypeFactory.LOCKHELD);
  }

  boolean hasLockPossiblyHeld(CFValue value) {
    return AnnotationUtils.containsSame(value.getAnnotations(), atypeFactory.LOCKPOSSIBLYHELD);
  }

  // This overrides computeNewValueAndInsert rather than insertValue, because insertOrRefine (which
  // processes postconditions such as @EnsuresLockHeld) calls computeNewValueAndInsert directly when
  // the store already has a value for the expression.
  @Override
  protected void computeNewValueAndInsert(
      JavaExpression je,
      @Nullable CFValue value,
      BinaryOperator<@Nullable CFValue> merger,
      boolean permitNondeterministic) {
    if (!shouldInsert(je, value, permitNondeterministic)) {
      return;
    }

    // Even with concurrent semantics enabled, a @LockHeld value must always be
    // stored for fields and @Pure method calls. This is sound because:
    //  * Another thread can never release the lock on the current thread, and
    //  * Locks are assumed to be effectively final, hence another thread will not
    //    side effect the lock expression that has value @LockHeld.
    if (hasLockHeld(value)) {
      if (je instanceof FieldAccess fieldAcc) {
        CFValue newValue = merger.apply(fieldValues.get(fieldAcc), value);
        if (newValue != null) {
          fieldValues.put(fieldAcc, newValue);
        }
      } else if (je instanceof MethodCall method) {
        CFValue newValue = merger.apply(methodCallExpressions.get(method), value);
        if (newValue != null) {
          methodCallExpressions.put(method, newValue);
        }
      }
    }

    super.computeNewValueAndInsert(je, value, merger, permitNondeterministic);
  }
}
