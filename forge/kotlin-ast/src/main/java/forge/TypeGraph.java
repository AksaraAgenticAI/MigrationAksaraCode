package forge;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.*;
import java.util.*;
import org.jetbrains.org.objectweb.asm.*;

/** Compiler-produced erased JVM types, hierarchy and direct bytecode dependencies. */
public final class TypeGraph {
    record Edge(String target,String kind) {}
    static final Comparator<Edge> ORDER=Comparator.comparing(Edge::target).thenComparing(Edge::kind);
    record Row(String owner,String source,SortedSet<Edge> edges) {}
    static void add(SortedSet<Edge> out,String owner,String target,String kind) {
        if(target!=null&&!target.equals(owner))out.add(new Edge(target,kind));
    }
    static void type(SortedSet<Edge> out,String owner,Type value,String kind) {
        switch(value.getSort()){
            case Type.OBJECT -> add(out,owner,value.getInternalName(),kind);
            case Type.ARRAY -> type(out,owner,value.getElementType(),kind);
            case Type.METHOD -> {
                for(Type arg:value.getArgumentTypes())type(out,owner,arg,kind);
                type(out,owner,value.getReturnType(),kind);
            }
            default -> {}
        }
    }
    static Row scan(byte[] bytes) {
        ClassReader reader=new ClassReader(bytes);
        String owner=reader.getClassName();
        SortedSet<Edge> edges=new TreeSet<>(ORDER);
        String[] source={null};
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public void visit(int v,int a,String n,String sig,String parent,String[] interfaces){
                add(edges,owner,parent,"extends");
                if(interfaces!=null)for(String i:interfaces)add(edges,owner,i,"interface");
            }
            @Override public void visitSource(String name,String debug){source[0]=name;}
            @Override public FieldVisitor visitField(int a,String n,String d,String s,Object value){
                type(edges,owner,Type.getType(d),"field-type");return null;
            }
            @Override public MethodVisitor visitMethod(int a,String n,String d,String sig,String[] exceptions){
                type(edges,owner,Type.getMethodType(d),"method-type");
                if(exceptions!=null)for(String e:exceptions)add(edges,owner,e,"throws");
                return new MethodVisitor(Opcodes.ASM9){
                    @Override public void visitTypeInsn(int opcode,String target){
                        type(edges,owner,target.startsWith("[")?Type.getType(target):Type.getObjectType(target),"type-instruction");
                    }
                    @Override public void visitFieldInsn(int opcode,String target,String name,String descriptor){
                        add(edges,owner,target,"field-owner");
                        type(edges,owner,Type.getType(descriptor),"field-access-type");
                    }
                    @Override public void visitMethodInsn(int opcode,String target,String name,String descriptor,boolean iface){
                        if(target.startsWith("["))type(edges,owner,Type.getType(target),"invoke-owner");
                        else add(edges,owner,target,"invoke-owner");
                        type(edges,owner,Type.getMethodType(descriptor),"invoke-type");
                    }
                    @Override public void visitInvokeDynamicInsn(String n,String d,Handle bootstrap,Object... args){
                        add(edges,owner,bootstrap.getOwner(),"bootstrap-owner");
                        type(edges,owner,Type.getMethodType(d),"dynamic-type");
                    }
                    @Override public void visitMultiANewArrayInsn(String d,int dims){
                        type(edges,owner,Type.getType(d),"array-type");
                    }
                    @Override public void visitLdcInsn(Object v){
                        if(v instanceof Type t)type(edges,owner,t,"class-literal");
                    }
                    @Override public void visitTryCatchBlock(Label start,Label end,Label handler,String t){
                        add(edges,owner,t,"catch-type");
                    }
                };
            }
        },ClassReader.SKIP_FRAMES);
        return new Row(owner,source[0],edges);
    }
    static String q(String s) {
        if(s==null)return "null";
        StringBuilder b=new StringBuilder("\"");
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c=='"'||c=='\\')b.append('\\').append(c);
            else if(c<32||Character.isSurrogate(c))b.append(String.format(Locale.ROOT,"\\u%04x",(int)c));
            else b.append(c);
        }
        return b.append('"').toString();
    }
    static void selfTest(){
        ClassWriter w=new ClassWriter(0);
        w.visit(Opcodes.V17,Opcodes.ACC_PUBLIC,"fixture/A",null,"fixture/B",new String[]{"fixture/I"});
        w.visitSource("A.kt",null);
        w.visitField(Opcodes.ACC_PUBLIC,"rows","[Lfixture/C;",null,null).visitEnd();
        w.visitMethod(Opcodes.ACC_ABSTRACT,"f","(Lfixture/D;)Lfixture/E;",null,null).visitEnd();
        w.visitEnd();
        Row row=scan(w.toByteArray());
        if(!"A.kt".equals(row.source())||!row.edges().containsAll(List.of(new Edge("fixture/B","extends"),new Edge("fixture/I","interface"),new Edge("fixture/C","field-type"),new Edge("fixture/D","method-type"),new Edge("fixture/E","method-type"))))
            throw new IllegalStateException("Compiler type graph fixture failed");
    }
    public static void main(String[] args)throws Exception{
        selfTest();
        if(args.length==1&&args[0].equals("--self-test"))return;
        if(args.length<3||!args[0].matches("[0-9a-f]{40,64}"))throw new IllegalArgumentException("commit output class-directory...");
        SortedMap<String,Row> rows=new TreeMap<>();
        for(int i=2;i<args.length;i++){
            Path root=Path.of(args[i]).toRealPath();
            if(!Files.isDirectory(root))throw new IOException("Not a class directory");
            try(var paths=Files.walk(root)){
                for(Path p:paths.filter(x->Files.isRegularFile(x)&&x.toString().endsWith(".class")).toList()){
                    Row row=scan(Files.readAllBytes(p));
                    if(rows.putIfAbsent(row.owner(),row)!=null)throw new IOException("Duplicate class "+row.owner());
                }
            }
        }
        if(rows.isEmpty())throw new IOException("No classes");
        Path out=Path.of(args[1]).toAbsolutePath();Files.createDirectories(out.getParent());
        try(BufferedWriter w=Files.newBufferedWriter(out,StandardCharsets.UTF_8)){
            w.write("{\"schema\":1,\"commit\":"+q(args[0])+",\"classes\":"+rows.size()+",\"scope\":\"compiled JVM erased types\"}");w.newLine();
            long edges=0,internal=0;
            for(Row row:rows.values()){
                w.write("{\"owner\":"+q(row.owner())+",\"sourceFile\":"+q(row.source())+",\"dependencies\":[");
                boolean first=true;
                for(Edge edge:row.edges()){
                    if(!first)w.write(",");first=false;
                    boolean scanned=rows.containsKey(edge.target());edges++;if(scanned)internal++;
                    w.write("{\"target\":"+q(edge.target())+",\"kind\":"+q(edge.kind())+",\"targetScanned\":"+scanned+"}");
                }
                w.write("]}");w.newLine();
            }
            w.write("{\"end\":true,\"edges\":"+edges+",\"internalEdges\":"+internal+",\"limitations\":[\"JVM erased descriptor types and direct bytecode references only; no Kotlin generic/nullability analysis, annotations, reflection, JNI or complete runtime dispatch.\",\"SourceFile is a basename and may describe generated or inlined code.\"]}");w.newLine();
        }
    }
}
