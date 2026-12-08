package forge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.jetbrains.org.objectweb.asm.*;

/** JVM symbolic invocation edges emitted by the real compiler, not source-name guesses. */
public final class BytecodeGraph {
    private static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c=='"'||c=='\\') b.append('\\').append(c);
            else if(c<32||Character.isSurrogate(c)) b.append(String.format(Locale.ROOT,"\\u%04x",(int)c));
            else b.append(c);
        }
        return b.append('"').toString();
    }
    private static String method(String owner,String name,String descriptor) {
        return "{\"owner\":"+quote(owner)+",\"name\":"+quote(name)+",\"descriptor\":"+quote(descriptor)+"}";
    }
    private static String kind(int opcode) {
        return switch(opcode) {
            case Opcodes.INVOKESTATIC -> "static";
            case Opcodes.INVOKESPECIAL -> "special";
            case Opcodes.INVOKEVIRTUAL -> "virtual";
            case Opcodes.INVOKEINTERFACE -> "interface";
            default -> throw new IllegalArgumentException("Unexpected invocation opcode");
        };
    }
    record MethodKey(String owner,String name,String descriptor) {}
    static Set<MethodKey> declarations(byte[] bytes) {
        Set<MethodKey> found=new HashSet<>();
        ClassReader reader=new ClassReader(bytes);
        String owner=reader.getClassName();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String sig,String[] exceptions) {
                found.add(new MethodKey(owner,name,descriptor));
                return null;
            }
        },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return found;
    }
    static String resolution(String owner,String name,String descriptor,Set<String> owners,Set<MethodKey> methods) {
        if(methods.contains(new MethodKey(owner,name,descriptor)))return "exact-declaration";
        return owners.contains(owner)?"owner-scanned-declaration-unresolved":"owner-outside-scope";
    }
    static List<String> edges(byte[] bytes,Set<String> scannedOwners,Set<MethodKey> methods) {
        List<String> rows=new ArrayList<>();
        ClassReader reader=new ClassReader(bytes);
        String owner=reader.getClassName();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String sig,String[] exceptions) {
                String from=method(owner,name,descriptor);
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int opcode,String target,String targetName,String targetDescriptor,boolean isInterface) {
                        rows.add("{\"from\":"+from+",\"target\":"+method(target,targetName,targetDescriptor)
                            +",\"kind\":"+quote(kind(opcode))+",\"targetOwnerScanned\":"+scannedOwners.contains(target)+",\"resolution\":"+quote(resolution(target,targetName,targetDescriptor,scannedOwners,methods))+"}");
                    }
                    @Override public void visitInvokeDynamicInsn(String name,String descriptor,Handle bootstrap,Object... args) {
                        rows.add("{\"from\":"+from+",\"kind\":\"dynamic-unresolved\",\"name\":"+quote(name)
                            +",\"descriptor\":"+quote(descriptor)+",\"bootstrap\":"+method(bootstrap.getOwner(),bootstrap.getName(),bootstrap.getDesc())+"}");
                    }
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return rows;
    }
    static void selfTest() {
        ClassWriter writer=new ClassWriter(0);
        writer.visit(Opcodes.V17,Opcodes.ACC_PUBLIC,"fixture/Caller",null,"java/lang/Object",null);
        MethodVisitor mv=writer.visitMethod(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC,"probe","()V",null,null);
        mv.visitCode();
        mv.visitMethodInsn(Opcodes.INVOKESTATIC,"fixture/Target","call","()V",false);
        mv.visitInsn(Opcodes.RETURN);mv.visitMaxs(0,0);mv.visitEnd();writer.visitEnd();
        byte[] fixture=writer.toByteArray();
        Set<String> owners=Set.of("fixture/Caller","fixture/Target");
        Set<MethodKey> methods=declarations(fixture);
        if(!methods.contains(new MethodKey("fixture/Caller","probe","()V")))throw new IllegalStateException("Missing declaration");
        methods.add(new MethodKey("fixture/Target","call","()V"));
        if(!resolution("fixture/Target","call","(I)V",owners,methods).equals("owner-scanned-declaration-unresolved")
            ||!resolution("external/Owner","call","()V",owners,methods).equals("owner-outside-scope"))throw new IllegalStateException("Resolution classification failed");
        List<String> rows=edges(fixture,owners,methods);
        if(rows.size()!=1||!rows.get(0).contains("\"kind\":\"static\"")||!rows.get(0).contains("\"targetOwnerScanned\":true")
            ||!rows.get(0).contains("\"descriptor\":\"()V\"")||!rows.get(0).contains("\"resolution\":\"exact-declaration\""))throw new IllegalStateException("Bytecode graph fixture failed");
    }
    public static void main(String[] args) throws Exception {
        selfTest();
        if(args.length==1&&args[0].equals("--self-test"))return;
        if(args.length<3||!args[0].matches("[0-9a-f]{40,64}"))throw new IllegalArgumentException("commit output class-directory...");
        SortedMap<String,Path> classes=new TreeMap<>();
        for(int i=2;i<args.length;i++) {
            Path root=Path.of(args[i]).toRealPath();
            if(!Files.isDirectory(root))throw new IOException("Class root not directory: "+root);
            try(var files=Files.walk(root)) {
                for(Path file:files.filter(p->Files.isRegularFile(p)&&p.toString().endsWith(".class")).sorted().toList()) {
                    String name=new ClassReader(Files.readAllBytes(file)).getClassName();
                    if(classes.putIfAbsent(name,file)!=null)throw new IOException("Duplicate class owner: "+name);
                }
            }
        }
        if(classes.isEmpty())throw new IOException("No compiled classes found");
        Path out=Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(out.getParent());
        Set<MethodKey> methods=new HashSet<>();
        for(Path file:classes.values())methods.addAll(declarations(Files.readAllBytes(file)));
        long count=0;
        try(BufferedWriter w=Files.newBufferedWriter(out,StandardCharsets.UTF_8)) {
            w.write("{\"schema\":2,\"commit\":"+quote(args[0])+",\"classes\":"+classes.size()+",\"declaredMethods\":"+methods.size()+",\"scope\":\"supplied compiled JVM class directories\",\"limitations\":[\"Symbolic owner/name/descriptor from JVM invocation instructions, not proof of virtual dispatch or reachability.\",\"Generated, synthetic and inlined code differ from source; reflection, JNI and dynamic bootstrap targets are unresolved.\"]}");
            w.newLine();
            for(var item:classes.entrySet()) {
                for(String row:edges(Files.readAllBytes(item.getValue()),classes.keySet(),methods)) {
                    w.write(row);w.newLine();count++;
                }
            }
            if(count==0)throw new IOException("No invocation instructions found");
            w.write("{\"end\":true,\"invocations\":"+count+"}");w.newLine();
        }
    }
}
