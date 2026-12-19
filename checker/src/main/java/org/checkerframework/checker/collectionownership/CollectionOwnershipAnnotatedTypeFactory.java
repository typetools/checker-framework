package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.collectionownership.qual.CollectionFieldDestructor;
import org.checkerframework.checker.collectionownership.qual.CreatesCollectionObligation;
import org.checkerframework.checker.collectionownership.qual.NotOwningCollection;
import org.checkerframework.checker.collectionownership.qual.OwningCollection;
import org.checkerframework.checker.collectionownership.qual.OwningCollectionBottom;
import org.checkerframework.checker.collectionownership.qual.OwningCollectionWithoutObligation;
import org.checkerframework.checker.mustcall.CreatesMustCallForToJavaExpression;
import org.checkerframework.checker.mustcall.MustCallAnnotatedTypeFactory;
import org.checkerframework.checker.mustcall.qual.MustCall;
import org.checkerframework.checker.mustcall.qual.NotOwning;
import org.checkerframework.checker.nullness.qual.EnsuresNonNullIf;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.resourceleak.MustCallConsistencyAnalyzer;
import org.checkerframework.checker.resourceleak.MustCallInference;
import org.checkerframework.checker.resourceleak.ResourceLeakChecker;
import org.checkerframework.checker.resourceleak.ResourceLeakUtils;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.UnderlyingAST;
import org.checkerframework.dataflow.cfg.block.ConditionalBlock;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NullLiteralNode;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionParseUtil;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.framework.flow.CFAbstractAnalysis.FieldInitialValue;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.typeannotator.ListTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.TypeAnnotator;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The annotated type factory for the Collection Ownership Checker. As the last checker in the
 * Resource Leak Checker hierarchy, its {@link #postAnalyze(ControlFlowGraph)} method checks that
 * must-call obligations are fulfilled.
 */
public class CollectionOwnershipAnnotatedTypeFactory
    extends GenericAnnotatedTypeFactory<
        CFValue,
        CollectionOwnershipStore,
        CollectionOwnershipTransfer,
        CollectionOwnershipAnalysis> {

  /**
   * The {@link MustCallAnnotatedTypeFactory} instance in the checker hierarchy. Used for getting
   * the {@code @MustCall} type of expressions.
   */
  private final MustCallAnnotatedTypeFactory mcAtf;

  /**
   * Map from a loop-condition {@code Tree} to its corresponding {@link DisposalLoopInfo}s. A loop
   * in a {@code finally} block can have a {@link DisposalLoopInfo} for each CFG copy of the loop,
   * and all of them have the same condition tree.
   */
  private final IdentityHashMap<Tree, List<DisposalLoopInfo>> conditionToDisposalLoopInfoMap =
      new IdentityHashMap<>();

  /**
   * Map from a loop's {@linkplain DisposalLoopInfo#loopConditionalBlock() conditional block} to its
   * {@link DisposalLoopInfo}.
   */
  private final IdentityHashMap<ConditionalBlock, DisposalLoopInfo>
      conditionalBlockToDisposalLoopInfoMap = new IdentityHashMap<>();

  /**
   * Map from a {@link DisposalLoopInfo} to the methods that the loop body definitely calls on the
   * iterated element, as a Called Methods type.
   */
  private final IdentityHashMap<DisposalLoopInfo, AnnotationMirror>
      disposalLoopInfoToCalledMethodsMap = new IdentityHashMap<>();

  /**
   * Map from a {@code forEach} call to the methods that its action definitely calls on every
   * element, as a Called Methods type.
   */
  private final IdentityHashMap<MethodInvocationTree, AnnotationMirror> forEachCalledMethods =
      new IdentityHashMap<>();

  /**
   * Map from the {@linkplain UnderlyingAST#getCode() code} of a CFG, such as a method body, a
   * lambda body, or an initializer, to the {@link DisposalLoopInfo}s discovered in it.
   */
  private final IdentityHashMap<Tree, Set<DisposalLoopInfo>> disposalLoopInfosByCode =
      new IdentityHashMap<>();

  /**
   * The {@code @}{@link NotOwningCollection} annotation. Used only as an argument to {@code
   * getAnnotationInHierarchy} and {@code getPrimaryAnnotationInHierarchy}.
   */
  public final AnnotationMirror TOP;

  /** The {@code @}{@link NotOwningCollection} annotation. Equals TOP. */
  public final AnnotationMirror NOTOWNINGCOLLECTION;

  /** The {@code @}{@link OwningCollection} annotation. */
  public final AnnotationMirror OWNINGCOLLECTION;

  /** The {@code @}{@link OwningCollectionWithoutObligation} annotation. */
  public final AnnotationMirror OWNINGCOLLECTIONWITHOUTOBLIGATION;

  /** The {@code @}{@link OwningCollectionBottom} annotation. */
  public final AnnotationMirror BOTTOM;

  /** The {@code value} element of the {@code @}{@link CollectionFieldDestructor} annotation. */
  private final ExecutableElement collectionFieldDestructorValueElement =
      TreeUtils.getMethod(CollectionFieldDestructor.class, "value", 0, processingEnv);

  /** The {@code element} element of the {@code @}{@link CreatesCollectionObligation} annotation. */
  private final ExecutableElement createsCollectionObligationElementElement =
      TreeUtils.getMethod(CreatesCollectionObligation.class, "element", 0, processingEnv);

  /** The {@code Iterator.hasNext()} method. */
  private final ExecutableElement iteratorHasNext =
      TreeUtils.getMethod("java.util.Iterator", "hasNext", 0, processingEnv);

  /** The {@code Iterable.forEach(Consumer)} method. */
  private final ExecutableElement iterableForEach =
      TreeUtils.getMethod("java.lang.Iterable", "forEach", 1, processingEnv);

  /** The {@code Collection.size()} and {@code Map.size()} methods. */
  private final List<ExecutableElement> sizeMethods =
      List.of(
          TreeUtils.getMethod("java.util.Collection", "size", 0, processingEnv),
          TreeUtils.getMethod("java.util.Map", "size", 0, processingEnv));

  /**
   * Method CFGs whose resource-leak post-analysis already ran after the first method analysis and
   * before any contained lambdas were analyzed.
   */
  private final Set<ControlFlowGraph> preLambdaPostAnalyzedMethods =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * The qualifiers of the collection ownership hierarchy. The {@code getCoType} methods return the
   * qualifier of a node in a store, of a tree, or in a set of annotations as one of these
   * constants, so that callers can {@code switch} on it or compare it with {@code ==}.
   */
  public enum CollectionOwnershipType {
    /** The @NotOwningCollection type. */
    NotOwningCollection,
    /** The @OwningCollection type. */
    OwningCollection,
    /** The @OwningCollectionWithoutObligation type. */
    OwningCollectionWithoutObligation,
    /** The @OwningCollectionBottom type. */
    OwningCollectionBottom
  }

  /** Classification of the argument inserted by a {@code @CreatesCollectionObligation} mutator. */
  public enum CollectionMutatorArgumentKind {
    /** The inserted argument is a resource collection, as in {@code addAll}. */
    BULK_RESOURCE_COLLECTION,
    /** The inserted argument is definitely non-owning at the call site. */
    DEFINITELY_NON_OWNING,
    /** The inserted argument may be owning or its ownership could not be proven. */
    MAY_BE_OWNING
  }

  /**
   * The method name used for CollectionObligations that represent an obligation of MustCallUnknown.
   * The leading space ensures this cannot coincide with an actual method name.
   */
  public static final String UNKNOWN_METHOD_NAME = " UNKNOWN";

  /**
   * Creates a CollectionOwnershipAnnotatedTypeFactory.
   *
   * @param checker the checker associated with this type factory
   */
  @SuppressWarnings("this-escape")
  public CollectionOwnershipAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);
    NOTOWNINGCOLLECTION = AnnotationBuilder.fromClass(elements, NotOwningCollection.class);
    TOP = NOTOWNINGCOLLECTION;
    OWNINGCOLLECTION = AnnotationBuilder.fromClass(elements, OwningCollection.class);
    OWNINGCOLLECTIONWITHOUTOBLIGATION =
        AnnotationBuilder.fromClass(elements, OwningCollectionWithoutObligation.class);
    BOTTOM = AnnotationBuilder.fromClass(elements, OwningCollectionBottom.class);
    mcAtf = ResourceLeakUtils.getMustCallAnnotatedTypeFactory(checker);
    this.postInit();
  }

  /**
   * Returns the {@link DisposalLoopInfo}s corresponding to the loop condition {@code tree}: one for
   * each CFG copy of the loop that {@link #postCFGConstruction} recorded.
   *
   * @param tree the condition tree
   * @return the {@link DisposalLoopInfo}s for condition {@code tree}; empty if {@link
   *     #postCFGConstruction} has not recorded one
   */
  public List<DisposalLoopInfo> getDisposalLoopInfosForConditionTree(Tree tree) {
    List<DisposalLoopInfo> result = conditionToDisposalLoopInfoMap.get(tree);
    return result == null ? Collections.emptyList() : Collections.unmodifiableList(result);
  }

  /**
   * Returns the {@link DisposalLoopInfo} whose {@linkplain DisposalLoopInfo#loopConditionalBlock()
   * conditional block} is {@code block}, if there is one.
   *
   * @param block a conditional block
   * @return the {@link DisposalLoopInfo} for {@code block}, or {@code null} if {@link
   *     #postCFGConstruction} has not recorded one
   */
  public @Nullable DisposalLoopInfo getDisposalLoopInfoForConditionalBlock(ConditionalBlock block) {
    return conditionalBlockToDisposalLoopInfoMap.get(block);
  }

  /**
   * Returns true if the body of {@code disposalLoopInfo} definitely calls all of {@code methods} on
   * every iterated element.
   *
   * @param disposalLoopInfo a disposal loop
   * @param methods the names of the methods to check, such as the must-call methods of the
   *     collection's elements
   * @return true if the loop body definitely calls all of {@code methods} on every iterated
   *     element; false if it does not, or if {@link #postCFGConstruction} has not recorded the loop
   */
  public boolean callsOnEveryElement(DisposalLoopInfo disposalLoopInfo, List<String> methods) {
    AnnotationMirror calledMethods = disposalLoopInfoToCalledMethodsMap.get(disposalLoopInfo);
    if (calledMethods == null) {
      return false;
    }
    RLCCalledMethodsAnnotatedTypeFactory rlAtf =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(this);
    return rlAtf
        .getQualifierHierarchy()
        .isSubtypeQualifiersOnly(
            calledMethods, rlAtf.createCalledMethods(methods.toArray(new String[0])));
  }

  /**
   * Returns true if the action of {@code forEachCall} definitely calls all of {@code methods} on
   * every element.
   *
   * @param forEachCall a possible {@code Iterable.forEach} call
   * @param methods the must-call methods to check
   * @return true if the action definitely calls all of {@code methods} on every element
   */
  public boolean callsOnEveryElement(MethodInvocationNode forEachCall, List<String> methods) {
    MethodInvocationTree tree = forEachCall.getTree();
    if (tree == null || !TreeUtils.isMethodInvocation(tree, iterableForEach, processingEnv)) {
      return false;
    }
    AnnotationMirror calledMethods =
        forEachCalledMethods.computeIfAbsent(
            tree, t -> new ForEachDisposalLoopMatcher(this).getCalledMethods(t));
    RLCCalledMethodsAnnotatedTypeFactory rlAtf =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(this);
    return rlAtf
        .getQualifierHierarchy()
        .isSubtypeQualifiersOnly(
            calledMethods, rlAtf.createCalledMethods(methods.toArray(new String[0])));
  }

  /**
   * Returns true if the checker should ignore exceptional control flow due to the given exception
   * type.
   *
   * @param exceptionType exception type
   * @return true if {@code exceptionType} is ignored by collection-ownership flow
   */
  @Override
  public boolean isIgnoredExceptionType(TypeMirror exceptionType) {
    return analysis.isIgnoredExceptionType(exceptionType);
  }

  /**
   * Records a {@link DisposalLoopInfo} and the methods its loop body is guaranteed to call on the
   * iterated element, indexed by the loop's condition tree and its conditional block.
   *
   * @param disposalLoopInfo the {@link DisposalLoopInfo}
   * @param calledMethods the methods that the loop body definitely calls on the iterated element,
   *     as a Called Methods type
   */
  private void recordDisposalLoop(
      DisposalLoopInfo disposalLoopInfo, AnnotationMirror calledMethods) {
    conditionToDisposalLoopInfoMap
        .computeIfAbsent(disposalLoopInfo.loopConditionTree(), k -> new ArrayList<>())
        .add(disposalLoopInfo);
    conditionalBlockToDisposalLoopInfoMap.put(
        disposalLoopInfo.loopConditionalBlock(), disposalLoopInfo);
    disposalLoopInfoToCalledMethodsMap.put(disposalLoopInfo, calledMethods);
  }

  /**
   * Discovers and stores the {@link DisposalLoopInfo}s for a {@code cfg}, which may be for a
   * method, a lambda, or an initializer. This discovery must happen before {@link
   * org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsTransfer#initialStore(UnderlyingAST,
   * List)} runs, which adds an {@code IteratedCollectionElement} for the element of each loop.
   *
   * @param cfg the CFG whose disposal loops to be discovered
   */
  public void discoverDisposalLoopInfos(ControlFlowGraph cfg) {
    Tree code = cfg.getUnderlyingAST().getCode();
    disposalLoopInfosByCode.put(
        code, new LinkedHashSet<>(new DisposalLoopScanner(this, cfg).scanTree(code)));
  }

  /**
   * Returns the {@link DisposalLoopInfo}s for the given underlying AST.
   *
   * @param underlyingAST the underlying AST whose disposal loops should be returned
   * @return an unmodifiable view of the disposal loops for {@code underlyingAST}
   */
  public Set<DisposalLoopInfo> getDisposalLoopInfos(UnderlyingAST underlyingAST) {
    Set<DisposalLoopInfo> disposalLoopInfos = disposalLoopInfosByCode.get(underlyingAST.getCode());
    if (disposalLoopInfos == null) {
      return Collections.emptySet();
    }
    return Collections.unmodifiableSet(disposalLoopInfos);
  }

  /**
   * Removes the {@link DisposalLoopInfo}s for the given underlying AST.
   *
   * @param underlyingAST the underlying AST whose disposal loops should be removed
   */
  private void removeDisposalLoopInfos(UnderlyingAST underlyingAST) {
    disposalLoopInfosByCode.remove(underlyingAST.getCode());
  }

  /**
   * Computes the called methods of the potential disposal loops in the code of {@code cfg}, which
   * {@link RLCCalledMethodsAnnotatedTypeFactory#postCFGConstruction} discovered earlier. For each
   * loop, {@link MustCallConsistencyAnalyzer#analyzeDisposalLoop} computes the methods that the
   * loop body definitely calls on the iterated element, and this method records them.
   *
   * <p>This runs before this checker's dataflow analysis of the code. During that analysis, {@link
   * CollectionOwnershipTransfer} certifies a recorded loop if its called methods cover the iterated
   * element's must-call methods. Later, the Resource Leak Checker's {@link
   * MustCallConsistencyAnalyzer} uses the recorded loops when it checks collection obligations.
   */
  @Override
  protected void postCFGConstruction(ControlFlowGraph cfg, UnderlyingAST ast) {
    Set<DisposalLoopInfo> disposalLoopInfos = getDisposalLoopInfos(ast);
    removeDisposalLoopInfos(ast);
    if (disposalLoopInfos.isEmpty()) {
      return;
    }

    MustCallConsistencyAnalyzer mustCallConsistencyAnalyzer =
        new MustCallConsistencyAnalyzer(ResourceLeakUtils.getResourceLeakChecker(this), true);
    for (DisposalLoopInfo disposalLoopInfo : disposalLoopInfos) {
      // Record a copy even if its body does not call the required methods, so that the transfer
      // function does not certify the loop on the strength of another copy of it.
      AnnotationMirror calledMethods =
          mustCallConsistencyAnalyzer.analyzeDisposalLoop(cfg, disposalLoopInfo);
      if (calledMethods != null) {
        recordDisposalLoop(disposalLoopInfo, calledMethods);
      }
    }
  }

  @Override
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    return new LinkedHashSet<>(
        Arrays.asList(
            NotOwningCollection.class,
            OwningCollection.class,
            OwningCollectionWithoutObligation.class,
            OwningCollectionBottom.class));
  }

  @Override
  public void setRoot(@Nullable CompilationUnitTree root) {
    super.setRoot(root);
    // postCFGConstruction removes each CFG's entry for disposalLoopInfosByCode; clear the
    // remaining fields at each compilation unit.
    conditionToDisposalLoopInfoMap.clear();
    conditionalBlockToDisposalLoopInfoMap.clear();
    disposalLoopInfoToCalledMethodsMap.clear();
    forEachCalledMethods.clear();
    preLambdaPostAnalyzedMethods.clear();
  }

  @Override
  protected ControlFlowGraph analyze(
      Queue<ClassAndStore<CollectionOwnershipStore>> classQueue,
      Queue<LambdaAndStore<CollectionOwnershipStore>> lambdaQueue,
      UnderlyingAST ast,
      List<FieldInitialValue<CFValue>> fieldValues,
      @Nullable ControlFlowGraph cfg,
      boolean isInitializationCode,
      boolean updateInitializationStore,
      boolean isStatic,
      @Nullable CollectionOwnershipStore capturedStore) {
    ControlFlowGraph result =
        super.analyze(
            classQueue,
            lambdaQueue,
            ast,
            fieldValues,
            cfg,
            isInitializationCode,
            updateInitializationStore,
            isStatic,
            capturedStore);
    if (cfg == null && ast.getKind() == UnderlyingAST.Kind.METHOD) {
      // Run the resource-leak post-analysis now, after the method's first analysis and before any
      // lambdas in it are reanalyzed (see RLCCalledMethodsAnnotatedTypeFactory#analyze).
      // postAnalyze skips the methods recorded here.
      runResourceLeakPostAnalyze(result);
      preLambdaPostAnalyzedMethods.add(result);
    }
    return result;
  }

  @Override
  public void postAnalyze(ControlFlowGraph cfg) {
    if (!preLambdaPostAnalyzedMethods.remove(cfg)) {
      runResourceLeakPostAnalyze(cfg);
    }
    super.postAnalyze(cfg);
  }

  /**
   * Runs the resource-leak post-analysis that must happen in the last checker in the Resource Leak
   * Checker hierarchy.
   *
   * @param cfg the CFG to analyze
   */
  private void runResourceLeakPostAnalyze(ControlFlowGraph cfg) {
    ResourceLeakChecker rlc = ResourceLeakUtils.getResourceLeakChecker(this);
    assert root != null : "@AssumeAssertion(nullness): at this point root is always nonnull";
    rlc.setRoot(root);
    MustCallConsistencyAnalyzer mustCallConsistencyAnalyzer =
        new MustCallConsistencyAnalyzer(rlc, false);
    mustCallConsistencyAnalyzer.analyze(cfg);
    RLCCalledMethodsAnnotatedTypeFactory cmAtf =
        (RLCCalledMethodsAnnotatedTypeFactory)
            ResourceLeakUtils.getRLCCalledMethodsChecker(this).getTypeFactory();
    // Inferring owning annotations for @Owning fields/parameters, @EnsuresCalledMethods for
    // finalizer methods, and @InheritableMustCall annotations for the class declarations.
    // MustCallInference writes to this factory's WPI, so check that one.
    if (getWholeProgramInference() != null) {
      if (cfg.getUnderlyingAST().getKind() == UnderlyingAST.Kind.METHOD) {
        MustCallInference.runMustCallInference(cmAtf, cfg, mustCallConsistencyAnalyzer);
      }
    }
  }

  /**
   * Returns true if the given type is a resource collection: a collection (see {@link
   * ResourceLeakUtils#isCollection}) whose element type has a non-empty or unknown {@code MustCall}
   * type.
   *
   * <p>This overload should be used only before computation of AnnotatedTypeMirrors is completed,
   * in particular in addComputedTypeAnnotations(AnnotatedTypeMirror).
   *
   * @param t the AnnotatedTypeMirror
   * @return true if t is a resource collection
   */
  public boolean isResourceCollection(TypeMirror t) {
    List<String> mcValues = getMustCallValuesOfElements(t);
    return mcValues != null && !mcValues.isEmpty();
  }

  /**
   * Returns true if the given element is a resource collection field that is declared as
   * {@code @OwningCollection}. Since that is the default, this method also returns true if the
   * field has no collection ownership annotation.
   *
   * @param elt a field that might be a resource collection
   * @return true if the element is a resource collection field that is {@code @OwningCollection} by
   *     declaration
   */
  public boolean isOwningCollectionField(@Nullable Element elt) {
    if (elt == null || !elt.getKind().isField()) {
      return false;
    }
    if (isResourceCollectionField(elt)) {
      AnnotationMirror anno = getAnnotatedType(elt).getPrimaryAnnotationInHierarchy(TOP);
      return anno != null
          && (AnnotationUtils.areSame(anno, OWNINGCOLLECTION)
              || AnnotationUtils.areSame(anno, OWNINGCOLLECTIONWITHOUTOBLIGATION));
    }
    return false;
  }

  /**
   * Returns true if the given expression evaluates to an owning collection field, as defined by
   * {@link #isOwningCollectionField(Element)}. The field may be in parentheses or cast, or it may
   * be either branch of a conditional expression.
   *
   * @param expr an expression
   * @return true if {@code expr} evaluates to an owning collection field
   */
  public boolean isOwningCollectionField(ExpressionTree expr) {
    expr = TreeUtils.withoutParensOrCasts(expr);
    if (expr instanceof ConditionalExpressionTree conditional) {
      return isOwningCollectionField(conditional.getTrueExpression())
          || isOwningCollectionField(conditional.getFalseExpression());
    }
    return isOwningCollectionField(TreeUtils.elementFromTree(expr));
  }

  /**
   * Returns true if the given element is a resource collection field. The must-call methods of the
   * field's elements come from the field's annotated type, so a type annotation on the element type
   * in a stub file, as in {@code List<@MustCall("close") Token>}, counts.
   *
   * @param elt an element
   * @return true if the element is a resource collection field
   */
  public boolean isResourceCollectionField(Element elt) {
    if (elt == null || !elt.getKind().isField()) {
      return false;
    }
    List<String> mcValues = getMustCallValuesOfElements(elt);
    return mcValues != null && !mcValues.isEmpty();
  }

  /**
   * Returns the must-call methods of the elements of the given variable, whose type is a
   * collection, or null if it is not a collection or if the must-call methods of its elements
   * cannot be determined. Unlike {@link #getMustCallValuesOfElements(TypeMirror)
   * getMustCallValuesOfElements(elt.asType())}, this method uses the variable's annotated type,
   * which includes type annotations from stub files.
   *
   * @param elt a variable, such as a field
   * @return the must-call methods of the elements of {@code elt}, or null
   */
  public @Nullable List<String> getMustCallValuesOfElements(Element elt) {
    return getMustCallValuesOfElements(mcAtf.getAnnotatedType(elt));
  }

  /**
   * Returns true if the given element is a resource collection parameter whose type is
   * {@code @OwningCollection}, written on it or inherited from an overridden method. A parameter
   * with no collection ownership annotation is {@code @NotOwningCollection}.
   *
   * @param elt an element
   * @return true if the element is a resource collection parameter whose type is
   *     {@code @OwningCollection}
   */
  public boolean isOwningCollectionParameter(Element elt) {
    AnnotationMirror anno = getResourceCollectionParameterQualifier(elt);
    return anno != null && AnnotationUtils.areSame(anno, OWNINGCOLLECTION);
  }

  /**
   * Returns true if the given element is a resource collection parameter whose type is
   * {@code @OwningCollectionWithoutObligation}, written on it or inherited from an overridden
   * method.
   *
   * @param elt an element
   * @return true if the element is a resource collection parameter whose type is
   *     {@code @OwningCollectionWithoutObligation}
   */
  public boolean isOwningCollectionWithoutObligationParameter(Element elt) {
    AnnotationMirror anno = getResourceCollectionParameterQualifier(elt);
    return anno != null && AnnotationUtils.areSame(anno, OWNINGCOLLECTIONWITHOUTOBLIGATION);
  }

  /**
   * Returns the collection ownership qualifier of the given parameter, written on it or inherited
   * from an overridden method, or null if the parameter is not a resource collection or has no
   * qualifier.
   *
   * @param elt an element
   * @return the collection ownership qualifier of {@code elt}, or null if {@code elt} is not a
   *     resource collection or has no qualifier
   */
  private @Nullable AnnotationMirror getResourceCollectionParameterQualifier(Element elt) {
    if (elt.getKind() != ElementKind.PARAMETER) {
      throw new BugInCF("Not a parameter: " + elt);
    }
    List<String> mcValues = getMustCallValuesOfElements(mcAtf.getAnnotatedType(elt));
    if (mcValues == null || mcValues.isEmpty()) {
      return null;
    }
    // Use the method's type, which includes a qualifier inherited from an overridden method.
    AnnotatedTypeMirror type = getAnnotatedType(elt);
    if (elt.getEnclosingElement() instanceof ExecutableElement method) {
      int index = method.getParameters().indexOf(elt);
      if (index >= 0) {
        type = getAnnotatedType(method).getParameterTypes().get(index);
      }
    }
    return type.getPrimaryAnnotationInHierarchy(TOP);
  }

  /**
   * Returns true if the given AST tree is a resource collection: a collection (see {@link
   * ResourceLeakUtils#isCollection}) whose element type has a non-empty or unknown {@code MustCall}
   * type.
   *
   * @param tree the tree
   * @return true if the tree is a resource collection
   */
  public boolean isResourceCollection(Tree tree) {
    if (tree == null) {
      return false;
    }
    List<String> mcValues = getMustCallValuesOfElements(tree);
    return mcValues != null && !mcValues.isEmpty();
  }

  /**
   * Returns true if the given method is annotated {@code @CreatesCollectionObligation}.
   *
   * @param methodElement the method
   * @return true if the method is annotated {@code @CreatesCollectionObligation}
   */
  public boolean isCreatesCollectionObligationMethod(ExecutableElement methodElement) {
    return getDeclAnnotation(methodElement, CreatesCollectionObligation.class) != null;
  }

  /**
   * Returns true if some {@code @CreatesMustCallFor} target of the invoked method, resolved at the
   * call site, is {@code this} (or {@code super}).
   *
   * @param node a method invocation
   * @return true if the invocation creates a must-call obligation for {@code this}
   */
  public boolean createsMustCallForThis(MethodInvocationNode node) {
    for (JavaExpression target : getCreatesMustCallForTargets(node)) {
      if (target instanceof ThisReference || target instanceof SuperReference) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the {@code @CreatesMustCallFor} targets of the invoked method, resolved at the call
   * site.
   *
   * @param node a method invocation
   * @return the {@code @CreatesMustCallFor} targets of the invocation
   */
  public List<JavaExpression> getCreatesMustCallForTargets(MethodInvocationNode node) {
    RLCCalledMethodsAnnotatedTypeFactory rlAtf =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(this);
    return CreatesMustCallForToJavaExpression.getCreatesMustCallForExpressionsAtInvocation(
        node, rlAtf, rlAtf);
  }

  /**
   * Returns true if the given tree is an invocation of {@code Iterator.hasNext()} or of a method
   * that overrides it.
   *
   * @param tree a tree
   * @return true if {@code tree} is an invocation of {@code Iterator.hasNext()}
   */
  boolean isIteratorHasNextCall(Tree tree) {
    return TreeUtils.isMethodInvocation(tree, iteratorHasNext, processingEnv);
  }

  /**
   * Returns true if the given tree is an invocation of {@code Collection.size()}, {@code
   * Map.size()}, or a method that overrides one of them.
   *
   * @param tree a tree
   * @return true if {@code tree} is an invocation of {@code Collection.size()} or {@code
   *     Map.size()}
   */
  boolean isSizeCall(Tree tree) {
    return TreeUtils.isMethodInvocation(tree, sizeMethods, processingEnv);
  }

  /**
   * Returns the argument whose obligation is transferred by a {@code @CreatesCollectionObligation}
   * call, or {@code null} if the call has no such argument. See {@link
   * CreatesCollectionObligation#element}.
   *
   * @param tree a method invocation tree
   * @return the inserted argument tree, or null if there is none
   */
  public @Nullable ExpressionTree getInsertedArgumentTree(MethodInvocationTree tree) {
    List<? extends ExpressionTree> args = tree.getArguments();
    int index = getInsertedParameterIndex(TreeUtils.elementFromUse(tree));
    return index >= 0 && index < args.size() ? args.get(index) : null;
  }

  /**
   * Returns the argument whose obligation is transferred by a {@code @CreatesCollectionObligation}
   * call, or {@code null} if the call has no such argument. See {@link
   * CreatesCollectionObligation#element}.
   *
   * @param node a method invocation node
   * @return the inserted argument node, or null if there is none
   */
  public @Nullable Node getInsertedArgumentNode(MethodInvocationNode node) {
    List<Node> args = node.getArguments();
    int index = getInsertedParameterIndex(node.getTarget().getMethod());
    return index >= 0 && index < args.size() ? args.get(index) : null;
  }

  /**
   * Returns the {@code element} of the given method's {@code @CreatesCollectionObligation}
   * annotation, which names the inserted parameter, or the empty string if it names none.
   *
   * @param method a method, which may inherit {@code @CreatesCollectionObligation}
   * @return the {@code element} of the method's {@code @CreatesCollectionObligation} annotation
   */
  public String getInsertedParameterReference(ExecutableElement method) {
    AnnotationMirror anno = getDeclAnnotation(method, CreatesCollectionObligation.class);
    return anno == null
        ? ""
        : AnnotationUtils.getElementValue(
            anno, createsCollectionObligationElementElement, String.class, "");
  }

  /**
   * Returns the index of the parameter that the given {@code @CreatesCollectionObligation} method
   * inserts: the parameter named by the annotation's {@code element}, or else the last parameter.
   *
   * @param method a method, which may inherit {@code @CreatesCollectionObligation}
   * @return the index of the inserted parameter, or -1 if the method has no parameters or {@code
   *     element} does not name one
   */
  public int getInsertedParameterIndex(ExecutableElement method) {
    int numParams = method.getParameters().size();
    String element = getInsertedParameterReference(method);
    if (element.isEmpty()) {
      return numParams - 1;
    }
    int paramIndex;
    try {
      paramIndex = JavaExpressionParseUtil.parameterIndex(element) - 1;
    } catch (NumberFormatException e) {
      // The parameter number is too large to be an int, so it names no parameter.
      return -1;
    }
    return paramIndex >= 0 && paramIndex < numParams ? paramIndex : -1;
  }

  /**
   * Returns true if the argument inserted by a {@code @CreatesCollectionObligation} call is the
   * null literal, even if it is cast.
   *
   * @param node a method invocation node
   * @return true if the inserted argument is {@code null}
   */
  public boolean insertsNull(MethodInvocationNode node) {
    Node inserted = getInsertedArgumentNode(node);
    return inserted != null && NodeUtils.removeCasts(inserted) instanceof NullLiteralNode;
  }

  /**
   * Returns true if the argument inserted by a {@code @CreatesCollectionObligation} call is the
   * null literal, even if it is cast.
   *
   * @param tree a method invocation tree
   * @return true if the inserted argument is {@code null}
   */
  public boolean insertsNull(MethodInvocationTree tree) {
    ExpressionTree inserted = getInsertedArgumentTree(tree);
    return inserted != null
        && TreeUtils.withoutParensOrCasts(inserted).getKind() == Tree.Kind.NULL_LITERAL;
  }

  /**
   * Classifies the argument inserted by a {@code @CreatesCollectionObligation} mutator call.
   *
   * <p>For a resource collection that the mutator inserts the elements of, as {@code addAll} does,
   * this returns {@link CollectionMutatorArgumentKind#BULK_RESOURCE_COLLECTION}. For a value that
   * the mutator inserts as a single element, this returns {@link
   * CollectionMutatorArgumentKind#DEFINITELY_NON_OWNING} only if ownership is definitely absent at
   * the call site.
   *
   * @param method the invoked mutator
   * @param insertedArgumentTree the inserted argument of a call to {@code method}
   * @return the inserted argument's ownership classification
   */
  public CollectionMutatorArgumentKind getCollectionMutatorArgumentKind(
      ExecutableElement method, @Nullable Tree insertedArgumentTree) {
    if (insertedArgumentTree == null) {
      return CollectionMutatorArgumentKind.MAY_BE_OWNING;
    }

    // A null literal, possibly cast, creates no obligation, even if its cast type is a resource
    // collection, as in `addAll((List<Resource>) null)`.
    TypeMirror typeMirror =
        TreeUtils.typeOf(TreeUtils.withoutParensOrCasts((ExpressionTree) insertedArgumentTree));
    if (typeMirror.getKind() == TypeKind.NULL) {
      return CollectionMutatorArgumentKind.DEFINITELY_NON_OWNING;
    }

    // A resource collection can itself be an element, as in `List<Bucket>.add(bucket)` where
    // `Bucket` extends `ArrayList<Resource>`.
    if (!insertsSingleElement(method) && isResourceCollection(insertedArgumentTree)) {
      return CollectionMutatorArgumentKind.BULK_RESOURCE_COLLECTION;
    }

    RLCCalledMethodsAnnotatedTypeFactory rlAtf =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(this);

    // If the inserted element is annotated as @NotOwning, then it's definitely not owning.  For a
    // local variable or parameter, this holds only if it still holds its original value; a
    // reassigned variable might hold an owning value, and is classified by the checks below.
    Element insertedElement = TreeUtils.elementFromTree(insertedArgumentTree);
    if (insertedElement != null
        && rlAtf.hasNotOwning(insertedElement)
        && (!(ElementUtils.isLocalVariable(insertedElement)
                || insertedElement.getKind() == ElementKind.PARAMETER)
            || ElementUtils.isEffectivelyFinal(insertedElement))) {
      return CollectionMutatorArgumentKind.DEFINITELY_NON_OWNING;
    }

    // If the inserted element is a parameter, and it has no explicit @Owning annotation, then it's
    // definitely not owning.  This holds only if the parameter still holds the argument; a
    // reassigned parameter is classified by the checks below.
    if (insertedElement != null
        && insertedElement.getKind() == ElementKind.PARAMETER
        && ElementUtils.isEffectivelyFinal(insertedElement)) {
      return !rlAtf.hasOwning(insertedElement)
          ? CollectionMutatorArgumentKind.DEFINITELY_NON_OWNING
          : CollectionMutatorArgumentKind.MAY_BE_OWNING;
    }

    // If the inserted element is a call to a method annotated @NotOwning, then it's definitely not
    // owning.
    if (insertedArgumentTree instanceof MethodInvocationTree mit) {
      ExecutableElement callee = TreeUtils.elementFromUse(mit);
      if (rlAtf.hasNotOwning(callee)) {
        return CollectionMutatorArgumentKind.DEFINITELY_NON_OWNING;
      }
    }

    AnnotatedTypeMirror mustCallType = mcAtf.getAnnotatedType(insertedArgumentTree);
    if (mustCallType.hasPrimaryAnnotation(NotOwning.class)) {
      return CollectionMutatorArgumentKind.DEFINITELY_NON_OWNING;
    }

    // Use the argument's effective must-call type rather than the declaration of its class:  an
    // expression of type `@MustCallUnknown Object` may be owning even though `Object` has no
    // must-call obligations.  A missing @MustCall annotation means @MustCallUnknown.
    AnnotationMirror mustCallAnno = mustCallType.getPrimaryAnnotation(MustCall.class);
    if (mustCallAnno != null && rlAtf.getMustCallValues(mustCallAnno).isEmpty()) {
      return CollectionMutatorArgumentKind.DEFINITELY_NON_OWNING;
    }

    return CollectionMutatorArgumentKind.MAY_BE_OWNING;
  }

  /**
   * Returns true if the given {@code @CreatesCollectionObligation} method inserts its inserted
   * parameter as a single element: the parameter's declared type is a subtype of the element type
   * of the class that declares the method. For example, returns true for {@code Collection.add(E)}
   * and false for {@code Collection.addAll(Collection<? extends E>)}.
   *
   * <p>{@link CollectionOwnershipVisitor} uses the same rule to validate the inserted parameter.
   *
   * @param method a {@code @CreatesCollectionObligation} method
   * @return true if {@code method} inserts its inserted parameter as a single element
   */
  /*package-private*/ boolean insertsSingleElement(ExecutableElement method) {
    int index = getInsertedParameterIndex(method);
    if (index < 0) {
      return false;
    }
    TypeMirror elementType =
        ResourceLeakUtils.getCollectionElementType(
            method.getEnclosingElement().asType(), processingEnv);
    return elementType != null
        && types.isSubtype(method.getParameters().get(index).asType(), elementType);
  }

  /**
   * Returns the must-call methods of the elements of the given collection type. For example, it
   * returns {@code ["close"]} for {@code List<Socket>}. Returns null if the type is not a
   * collection, or if the must-call methods of its elements cannot be determined.
   *
   * @param atm a type, or null if the type is not available
   * @return the must-call methods of the elements of {@code atm}, or null
   */
  public @Nullable List<String> getMustCallValuesOfElements(@Nullable AnnotatedTypeMirror atm) {
    if (atm == null) {
      return null;
    }
    AnnotatedTypeMirror annotatedElementType =
        ResourceLeakUtils.getCollectionElementTypeArgument(atm, processingEnv);
    if (annotatedElementType != null) {
      return ResourceLeakUtils.getMustCallValues(annotatedElementType, mcAtf);
    }
    return getMustCallValuesOfElements(atm.getUnderlyingType());
  }

  /**
   * Returns the must-call methods of the elements of the given tree's collection type. Returns null
   * if the tree is not an expression or variable, if its type is not a collection, or if the
   * must-call methods of its elements cannot be determined.
   *
   * @param tree the AST tree
   * @return the must-call methods of the elements of {@code tree}'s type, or null
   */
  public @Nullable List<String> getMustCallValuesOfElements(Tree tree) {
    if (!(TreeUtils.isExpressionTree(tree) || tree instanceof VariableTree)) {
      return null;
    }
    return getMustCallValuesOfElements(mcAtf.getAnnotatedType(tree));
  }

  /**
   * Returns the must-call methods of the elements of the given collection type. For example, it
   * returns {@code ["close"]} for {@code List<Socket>}. Returns null if the type is not a
   * collection, or if the must-call methods of its elements cannot be determined.
   *
   * @param t a type
   * @return the must-call methods of the elements of {@code t}, or null
   */
  public @Nullable List<String> getMustCallValuesOfElements(TypeMirror t) {
    TypeMirror elementType = ResourceLeakUtils.getCollectionElementType(t, processingEnv);
    return elementType == null ? null : ResourceLeakUtils.getMustCallValues(elementType, mcAtf);
  }

  /**
   * Returns the flow-sensitive {@code CollectionOwnershipType} that the given node has in the given
   * store.
   *
   * @param node the node
   * @param coStore the store
   * @return the {@code CollectionOwnershipType} that the given node has in the given store, or
   *     {@code null} if no information is available
   */
  public @Nullable CollectionOwnershipType getCoType(
      Node node, @Nullable CollectionOwnershipStore coStore) {
    return getCoType(JavaExpression.fromNode(node), coStore);
  }

  /**
   * Returns the flow-sensitive {@code CollectionOwnershipType} that the given expression has in the
   * given store.
   *
   * @param jx the expression
   * @param coStore the store
   * @return the {@code CollectionOwnershipType} that the given expression has in the given store,
   *     or {@code null} if no information is available
   */
  public @Nullable CollectionOwnershipType getCoType(
      JavaExpression jx, @Nullable CollectionOwnershipStore coStore) {
    if (coStore == null) {
      return null;
    }
    if (!CFAbstractStore.canInsertJavaExpression(jx)) {
      return null;
    }
    CFValue storeVal = coStore.getValue(jx);
    if (storeVal == null) {
      return null;
    }
    return getCoType(storeVal.getAnnotations());
  }

  /**
   * Returns the flow-sensitive {@code CollectionOwnershipType} of the given tree.
   *
   * @param tree the tree
   * @return the {@code CollectionOwnershipType} that the given tree has, or {@code null} if no
   *     information is available
   */
  public @Nullable CollectionOwnershipType getCoType(Tree tree) {
    JavaExpression jx;
    if (tree instanceof ExpressionTree expressionTree) {
      jx = JavaExpression.fromTree(expressionTree);
    } else if (tree instanceof VariableTree variableTree) {
      jx = JavaExpression.fromVariableTree(variableTree);
    } else {
      return null;
    }
    if (!CFAbstractStore.canInsertJavaExpression(jx)) {
      return null;
    }
    CollectionOwnershipStore coStore = getStoreBefore(tree);
    if (coStore == null) {
      return null;
    }
    CFValue storeVal = coStore.getValue(jx);
    if (storeVal == null) {
      return null;
    }
    return getCoType(storeVal.getAnnotations());
  }

  /**
   * Utility method to extract the {@code CollectionOwnershipType} from a collection of {@code
   * AnnotationMirror}s.
   *
   * @param annos the {@code AnnotationMirror} collection; null elements are ignored
   * @return the extracted {@code CollectionOwnershipType} from annos, or {@code null} if no element
   *     of annos corresponds to a {@code CollectionOwnershipType}
   */
  public @Nullable CollectionOwnershipType getCoType(
      Collection<? extends @Nullable AnnotationMirror> annos) {
    for (AnnotationMirror anm : annos) {
      if (anm == null) {
        continue;
      }
      if (AnnotationUtils.areSame(anm, NOTOWNINGCOLLECTION)) {
        return CollectionOwnershipType.NotOwningCollection;
      } else if (AnnotationUtils.areSame(anm, OWNINGCOLLECTION)) {
        return CollectionOwnershipType.OwningCollection;
      } else if (AnnotationUtils.areSame(anm, OWNINGCOLLECTIONWITHOUTOBLIGATION)) {
        return CollectionOwnershipType.OwningCollectionWithoutObligation;
      } else if (AnnotationUtils.areSame(anm, BOTTOM)) {
        return CollectionOwnershipType.OwningCollectionBottom;
      }
    }
    return null;
  }

  /**
   * Returns the field names in the {@code @CollectionFieldDestructor} annotation that the given
   * method has or an empty list if there is no such annotation.
   *
   * @param method the method
   * @return the field names in the method's {@code @CollectionFieldDestructor} annotation, or an
   *     empty list if there is no such annotation
   */
  public List<String> getCollectionFieldDestructorAnnoFields(ExecutableElement method) {
    AnnotationMirror collectionFieldDestructorAnno =
        getDeclAnnotation(method, CollectionFieldDestructor.class);
    if (collectionFieldDestructorAnno == null) {
      return Collections.emptyList();
    }
    return AnnotationUtils.getElementValueArray(
        collectionFieldDestructorAnno, collectionFieldDestructorValueElement, String.class);
  }

  /**
   * Returns true if the given method is annotated {@code @CollectionFieldDestructor} for the given
   * field of {@code this}.
   *
   * @param method a method
   * @param field a field
   * @return true if {@code method} is a {@code @CollectionFieldDestructor} for {@code field}
   */
  public boolean isCollectionFieldDestructorFor(ExecutableElement method, VariableElement field) {
    for (String fieldName : getCollectionFieldDestructorAnnoFields(method)) {
      if (expressionIsFieldAccess(fieldName, method, field)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given expression {@code e}, written in an annotation on {@code method},
   * refers to {@code this.field}, such as {@code "field"} or {@code "this.field"}, but not {@code
   * "other.field"}.
   *
   * <p>The expression is resolved in the context of {@code method}'s declaring class, so an
   * expression in an inherited method does not refer to a field that a subclass declares to hide a
   * field of the same name.
   *
   * @param e the expression
   * @param method the method whose annotation contains {@code e}
   * @param field the field
   * @return true if {@code e} refers to {@code this.field}
   */
  public boolean expressionIsFieldAccess(
      String e, ExecutableElement method, VariableElement field) {
    try {
      JavaExpression je = StringToJavaExpression.atMethodDecl(e, method, this.checker);
      return je instanceof FieldAccess fieldAccess
          && fieldAccess.getField().equals(field)
          && (fieldAccess.getReceiver() instanceof ThisReference || fieldAccess.isStatic());
    } catch (JavaExpressionParseException ex) {
      // The parsing error will be reported elsewhere, assuming e was derived from an
      // annotation.
      return false;
    }
  }

  @Override
  protected TypeAnnotator createTypeAnnotator() {
    return new ListTypeAnnotator(
        super.createTypeAnnotator(), new CollectionOwnershipTypeAnnotator(this));
  }

  /**
   * The TypeAnnotator for the Collection Ownership type system. It gives the receiver, return type,
   * and parameters of a method the collection ownership qualifiers that are not written:
   *
   * <ol>
   *   <li>An overriding method takes them from the methods it overrides, so that it follows the
   *       same contract.
   *   <li>A method that returns a resource collection gives the caller its obligations, so the
   *       return type is {@code @OwningCollection}. A constructor's return type is
   *       {@code @OwningCollectionWithoutObligation}.
   *   <li>A receiver or parameter that could be a resource collection is
   *       {@code @NotOwningCollection}: the method does not take ownership of it, so a caller can
   *       pass any collection. A method that discards elements or takes ownership has to be
   *       annotated.
   * </ol>
   */
  private class CollectionOwnershipTypeAnnotator extends TypeAnnotator {

    /**
     * Creates a CollectionOwnershipTypeAnnotator.
     *
     * @param atypeFactory the type factory
     */
    public CollectionOwnershipTypeAnnotator(AnnotatedTypeFactory atypeFactory) {
      super(atypeFactory);
    }

    @Override
    public Void visitExecutable(AnnotatedExecutableType t, Void p) {
      AnnotatedDeclaredType receiverType = t.getReceiverType();
      AnnotatedTypeMirror returnType = t.getReturnType();
      List<? extends AnnotatedTypeMirror> paramTypes = t.getParameterTypes();

      // Only the receiver of a collection class inherits a qualifier. The receiver of any other
      // class, such as one that overrides toString(), keeps its default.
      boolean inheritsReceiver =
          receiverType != null
              && ResourceLeakUtils.isCollection(receiverType.getUnderlyingType(), processingEnv);
      Map<AnnotatedDeclaredType, ExecutableElement> overriddenMethods =
          AnnotatedTypes.overriddenMethods(
              elements, CollectionOwnershipAnnotatedTypeFactory.this, t.getElement());
      // The return type must be a subtype of the return type of each overridden method, so it
      // inherits the greatest lower bound of their qualifiers.  For example, a method that
      // overrides methods that return @NotOwningCollection and @OwningCollection returns
      // @OwningCollection.
      boolean inheritsReturn = isMissingAnnotation(returnType);
      AnnotationMirror inheritedReturnAnno = null;
      // The receiver and each parameter type must be a supertype of the corresponding type of each
      // overridden method, so they inherit the least upper bound of their qualifiers.  For example,
      // a parameter that overrides @NotOwningCollection and @OwningCollection parameters is
      // @NotOwningCollection.
      AnnotationMirror inheritedReceiverAnno = null;
      List<@Nullable AnnotationMirror> inheritedParamAnnos =
          new ArrayList<>(Collections.nCopies(paramTypes.size(), null));
      for (ExecutableElement overriddenElt : overriddenMethods.values()) {
        AnnotatedExecutableType overridden =
            CollectionOwnershipAnnotatedTypeFactory.this.getAnnotatedType(overriddenElt);
        if (inheritsReceiver) {
          AnnotatedDeclaredType overriddenReceiver = overridden.getReceiverType();
          assert receiverType != null && overriddenReceiver != null
              : "@AssumeAssertion(nullness): an overriding method and the method it overrides are instance methods";
          inheritedReceiverAnno = lubOfInherited(inheritedReceiverAnno, overriddenReceiver);
        }
        AnnotationMirror overriddenReturnAnno =
            overridden.getReturnType().getPrimaryAnnotationInHierarchy(TOP);
        if (inheritsReturn && !isMissingAnnotation(overriddenReturnAnno)) {
          inheritedReturnAnno =
              inheritedReturnAnno == null
                  ? overriddenReturnAnno
                  : getQualifierHierarchy()
                      .greatestLowerBoundQualifiersOnly(inheritedReturnAnno, overriddenReturnAnno);
        }
        List<? extends AnnotatedTypeMirror> overriddenParamTypes = overridden.getParameterTypes();
        for (int i = 0; i < overriddenParamTypes.size() && i < paramTypes.size(); i++) {
          inheritedParamAnnos.set(
              i, lubOfInherited(inheritedParamAnnos.get(i), overriddenParamTypes.get(i)));
        }
      }

      if (inheritedReturnAnno != null) {
        returnType.replaceAnnotation(inheritedReturnAnno);
      }
      if (receiverType != null && inheritedReceiverAnno != null) {
        inheritQualifier(receiverType, inheritedReceiverAnno);
      }
      for (int i = 0; i < paramTypes.size(); i++) {
        AnnotationMirror inheritedParamAnno = inheritedParamAnnos.get(i);
        if (inheritedParamAnno != null) {
          inheritQualifier(paramTypes.get(i), inheritedParamAnno);
        }
      }

      if (isMissingAnnotation(returnType)
          && (isResourceCollection(returnType.getUnderlyingType())
              || (ResourceLeakUtils.isCollection(returnType.getUnderlyingType(), processingEnv)
                  && isResourceCollectionAnnotated(
                      mcAtf.getAnnotatedType(t.getElement()).getReturnType())))) {
        returnType.replaceAnnotation(
            t.getElement().getKind() == ElementKind.CONSTRUCTOR
                ? OWNINGCOLLECTIONWITHOUTOBLIGATION
                : OWNINGCOLLECTION);
      }

      if (receiverType != null) {
        defaultToNotOwningCollection(receiverType, t.getElement(), -1);
      }
      for (int i = 0; i < paramTypes.size(); i++) {
        defaultToNotOwningCollection(paramTypes.get(i), t.getElement(), i);
      }

      return super.visitExecutable(t, p);
    }

    /**
     * Returns the least upper bound of {@code inherited} and the qualifier of {@code
     * overriddenType}, ignoring a missing qualifier.
     *
     * @param inherited the least upper bound of the qualifiers of the corresponding types of the
     *     overridden methods seen so far, or null if none of them has a qualifier
     * @param overriddenType the receiver or a parameter type of an overridden method
     * @return the least upper bound of {@code inherited} and the qualifier of {@code
     *     overriddenType}, or null if neither is present
     */
    private @Nullable AnnotationMirror lubOfInherited(
        @Nullable AnnotationMirror inherited, AnnotatedTypeMirror overriddenType) {
      AnnotationMirror overriddenAnno = overriddenType.getPrimaryAnnotationInHierarchy(TOP);
      if (isMissingAnnotation(overriddenAnno)) {
        return inherited;
      }
      return inherited == null
          ? overriddenAnno
          : getQualifierHierarchy().leastUpperBoundQualifiersOnly(inherited, overriddenAnno);
    }

    /**
     * Gives a receiver or parameter type in an overriding method the qualifier that it inherits
     * from the methods that it overrides, if the type has no qualifier.
     *
     * @param type the receiver or a parameter type of the overriding method, which this method
     *     side-effects
     * @param inheritedAnno the qualifier that {@code type} inherits
     */
    private void inheritQualifier(AnnotatedTypeMirror type, AnnotationMirror inheritedAnno) {
      if (isMissingAnnotation(type)) {
        type.replaceAnnotation(inheritedAnno);
      }
    }

    /**
     * Makes the given receiver or parameter type {@code @NotOwningCollection} if it could be a
     * resource collection and has no qualifier. For a parameter, the must-call type of the
     * parameter, which includes the type annotations of a stub file, also determines whether it is
     * a resource collection: a stub file can declare a parameter of type {@code List<Token>} to
     * have type {@code List<@MustCall("close") Token>}.
     *
     * @param type a receiver or parameter type, which this method side-effects
     * @param method the method whose receiver or parameter type is {@code type}
     * @param paramIndex the index of the parameter whose type is {@code type}, or -1 if {@code
     *     type} is the receiver type
     */
    private void defaultToNotOwningCollection(
        AnnotatedTypeMirror type, ExecutableElement method, int paramIndex) {
      if (!isMissingAnnotation(type)) {
        return;
      }
      TypeMirror underlying = type.getUnderlyingType();
      if (couldBeResourceCollection(underlying)
          || (paramIndex >= 0
              && ResourceLeakUtils.isCollection(underlying, processingEnv)
              && isResourceCollectionAnnotated(
                  mcAtf.getAnnotatedType(method).getParameterTypes().get(paramIndex)))) {
        type.replaceAnnotation(NOTOWNINGCOLLECTION);
      }
    }
  }

  /**
   * {@inheritDoc}
   *
   * <p>Also makes the return type bottom if, at this call, it is not a resource collection. For
   * example, {@link Iterable#iterator()} returns {@code @NotOwningCollection}, but {@code
   * stringList.iterator()} returns bottom: an {@code Iterator<String>} never holds resources. The
   * must-call type of the result at this call, which includes the type annotations of a stub file,
   * determines whether it is a resource collection: a stub file can declare a method that returns
   * {@code List<Token>} to return {@code List<@MustCall("close") Token>}.
   */
  @Override
  protected ParameterizedExecutableType methodFromUse(
      ExpressionTree tree,
      ExecutableElement methodElt,
      AnnotatedTypeMirror receiverType,
      boolean inferTypeArgs) {
    ParameterizedExecutableType result =
        super.methodFromUse(tree, methodElt, receiverType, inferTypeArgs);
    AnnotatedTypeMirror returnType = result.executableType().getReturnType();
    if (returnType.getKind() == TypeKind.DECLARED
        && !isResourceCollection(returnType.getUnderlyingType())
        && !(tree instanceof MethodInvocationTree invocation
            && ResourceLeakUtils.isCollection(returnType.getUnderlyingType(), processingEnv)
            && isResourceCollectionAnnotated(
                mcAtf.methodFromUse(invocation).executableType().getReturnType()))) {
      returnType.replaceAnnotation(BOTTOM);
    }
    return result;
  }

  /**
   * Returns true if {@code mustCallType} is a resource collection: a collection whose element type
   * has a non-empty or unknown {@code MustCall} type. Unlike {@link
   * #isResourceCollection(TypeMirror)}, this method reads the must-call type of the elements from
   * the annotated type, which includes the type annotations of a stub file.
   *
   * @param mustCallType a type from the Must Call type factory
   * @return true if {@code mustCallType} is a resource collection
   */
  private boolean isResourceCollectionAnnotated(AnnotatedTypeMirror mustCallType) {
    List<String> mcValues = getMustCallValuesOfElements(mustCallType);
    return mcValues != null && !mcValues.isEmpty();
  }

  /**
   * Returns true if the given type has no collection ownership qualifier, or has the default
   * qualifier, bottom.
   *
   * @param type a type
   * @return true if the type has no collection ownership qualifier other than bottom
   */
  private boolean isMissingAnnotation(AnnotatedTypeMirror type) {
    return isMissingAnnotation(type.getAnnotationInHierarchy(TOP));
  }

  /**
   * Returns true if the given collection ownership qualifier is missing or is the default
   * qualifier, bottom.
   *
   * @param anno a collection ownership qualifier, or null if there is none
   * @return true if {@code anno} is null or bottom
   */
  @EnsuresNonNullIf(expression = "#1", result = false)
  private boolean isMissingAnnotation(@Nullable AnnotationMirror anno) {
    return anno == null || AnnotationUtils.areSameByName(BOTTOM, anno);
  }

  /**
   * Returns true if a value of the given type could be a resource collection. That is the case for
   * {@code Object}, and for a collection whose element type is a type variable, a wildcard, or a
   * type whose must-call methods are non-empty or unknown. For example, it is true for {@code
   * List<T>}, {@code List<?>}, and {@code List<Socket>}, and false for {@code List<String>}.
   *
   * @param type a type
   * @return true if a value of the given type could be a resource collection
   */
  private boolean couldBeResourceCollection(TypeMirror type) {
    if (TypesUtils.isObject(type)) {
      return true;
    }
    TypeMirror elementType = ResourceLeakUtils.getCollectionElementType(type, processingEnv);
    if (elementType == null) {
      return false;
    }
    if (elementType.getKind() == TypeKind.TYPEVAR || elementType.getKind() == TypeKind.WILDCARD) {
      return true;
    }
    List<String> mcValues = ResourceLeakUtils.getMustCallValues(elementType, mcAtf);
    return mcValues == null || !mcValues.isEmpty();
  }

  /**
   * {@inheritDoc}
   *
   * <p>In a class that cannot hold resources, {@code this} is bottom, so that the class's methods
   * can call each other. By default, {@code this} has the qualifier of the enclosing method's
   * receiver, and in such a class the receivers differ. For example, in
   *
   * <pre>{@code
   * class StringIterator implements Iterator<String> {
   *   private boolean inRange() { ... }
   *   public boolean hasNext() { return inRange(); }
   * }
   * }</pre>
   *
   * {@code hasNext()} inherits a {@code @NotOwningCollection} receiver from {@code
   * Iterator.hasNext()}, but {@code inRange()} has a bottom receiver, so the call {@code inRange()}
   * would be rejected.
   */
  @Override
  public @Nullable AnnotatedDeclaredType getSelfType(Tree tree) {
    AnnotatedDeclaredType selfType = super.getSelfType(tree);
    if (selfType == null || isResourceCollection(selfType.getUnderlyingType())) {
      return selfType;
    }
    AnnotatedDeclaredType bottomSelfType = selfType.deepCopy();
    bottomSelfType.replaceAnnotation(BOTTOM);
    return bottomSelfType;
  }

  /*
   * Defaults a use of a resource collection field to @OwningCollection, or, for a field of `this`
   * in a constructor, to @OwningCollectionWithoutObligation.
   */
  @Override
  protected void addComputedTypeAnnotations(Tree tree, AnnotatedTypeMirror type, boolean iUseFlow) {
    super.addComputedTypeAnnotations(tree, type, iUseFlow);

    if (type.getKind() != TypeKind.DECLARED) {
      return;
    }
    Element elt = TreeUtils.elementFromTree(tree);
    if (elt != null
        && elt.getKind() == ElementKind.FIELD
        && isResourceCollectionField(elt)
        && isMissingAnnotation(type)) {
      // A lambda in a constructor can run after the constructor returns, so the constructor
      // default does not apply in it.
      TreePath currentPath = getPath(tree);
      Tree enclosingMethodOrLambda =
          currentPath == null ? null : TreePathUtil.enclosingMethodOrLambda(currentPath);
      ExecutableElement constructor =
          enclosingMethodOrLambda instanceof MethodTree methodTree
                  && TreeUtils.isConstructor(methodTree)
              ? TreeUtils.elementFromDeclaration(methodTree)
              : null;
      boolean inConstructor = constructor != null;
      // The constructor default applies only to fields of the object being constructed, not to
      // fields of another object such as `other.items`, nor to a field of an outer class in a
      // constructor of an inner class.
      boolean isFieldOfThis =
          constructor != null
              && (!(tree instanceof ExpressionTree exprTree) || TreeUtils.isSelfAccess(exprTree))
              && types.isSubtype(
                  types.erasure(constructor.getEnclosingElement().asType()),
                  types.erasure(elt.getEnclosingElement().asType()));
      type.replaceAnnotation(
          inConstructor && isFieldOfThis ? OWNINGCOLLECTIONWITHOUTOBLIGATION : OWNINGCOLLECTION);
    }
  }

  // Defaults resource collection fields to @OwningCollection, and gives a use of a resource
  // collection parameter in its method the parameter's qualifier.
  //
  // A resource collection is an Iterable or Iterator whose elements have a non-empty must-call
  // type; see isResourceCollection(TypeMirror).
  @Override
  public void addComputedTypeAnnotations(Element elt, AnnotatedTypeMirror type) {
    super.addComputedTypeAnnotations(elt, type);

    if (elt instanceof VariableElement) {
      if (elt.getKind() == ElementKind.FIELD
          ? isResourceCollectionField(elt)
          : isResourceCollection(type.getUnderlyingType())) {
        if (elt.getKind() == ElementKind.FIELD) {
          if (isMissingAnnotation(type)) {
            type.replaceAnnotation(OWNINGCOLLECTION);
          }
        } else if (elt.getKind() == ElementKind.PARAMETER) {
          ExecutableElement method = (ExecutableElement) elt.getEnclosingElement();
          int index = method.getParameters().indexOf(elt);
          if (index >= 0) {
            AnnotationMirror paramAnno =
                getAnnotatedType(method)
                    .getParameterTypes()
                    .get(index)
                    .getAnnotationInHierarchy(TOP);
            if (paramAnno != null) {
              type.replaceAnnotation(paramAnno);
            }
          }
        }
      } else if (elt.getKind() == ElementKind.LOCAL_VARIABLE) {
        // Locals default to top. Where dataflow has no value for a local, such as in a catch block
        // reached only through ignored exceptions, its declared type is used, and checks that do
        // not skip unreachable code, such as the thrown type of a throw statement, would fail.
        // Collection ownership is not meaningful for a non-collection local, so keep it at bottom.
        AnnotationMirror localAnno = type.getAnnotationInHierarchy(TOP);
        if (localAnno == null || AnnotationUtils.areSameByName(TOP, localAnno)) {
          type.replaceAnnotation(BOTTOM);
        }
      }
    }
  }
}
