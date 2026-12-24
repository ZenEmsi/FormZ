package dev.formz.fabric.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.fabricmc.loader.api.FabricLoader;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** In-game file browser. All callbacks run on the Minecraft client thread. */
final class StudioFiles extends Screen {
    private enum Mode { OPEN, FOLDER, SAVE }
    private static Path lastDirectory;
    private final Screen parent;
    private final Mode mode;
    private final String[] extensions;
    private final Consumer<Path> selected;
    private Path directory,selection;
    private String location,filename,message="";
    private boolean roots,overwrite;
    private int page;
    private long lastClick;
    private Path lastClicked;
    private List<Path> entries=List.of();
    private EditBox pathBox;

    private StudioFiles(Screen parent,String title,Mode mode,String suggested,Consumer<Path> selected,String... extensions) {
        super(Component.literal(title));this.parent=parent;this.mode=mode;this.selected=selected;
        this.extensions=Arrays.stream(extensions).map(s->s.toLowerCase(Locale.ROOT)).toArray(String[]::new);
        directory=lastDirectory!=null && Files.isDirectory(lastDirectory)?lastDirectory:FabricLoader.getInstance().getGameDir();
        location=directory.toAbsolutePath().normalize().toString();filename=suggested==null?"":suggested;
    }
    static void open(Screen parent,String title,Consumer<Path> action,String... extensions) {
        show(new StudioFiles(parent,title,Mode.OPEN,null,action,extensions));
    }
    static void folder(Screen parent,String title,Consumer<Path> action) {
        show(new StudioFiles(parent,title,Mode.FOLDER,null,action));
    }
    static void save(Screen parent,String title,String name,Consumer<Path> action,String... extensions) {
        show(new StudioFiles(parent,title,Mode.SAVE,name,action,extensions));
    }
    private static void show(StudioFiles browser){Minecraft.getInstance().gui.setScreen(browser);}
    private int x(){return Math.max(8,(width-560)/2);}
    private int w(){return Math.min(560,width-16);}
    private int rows(){return Math.max(1,(height-(mode==Mode.SAVE?148:124))/21);}
    private boolean accepts(Path p) {
        if(extensions.length==0)return true;
        String name=p.getFileName().toString().toLowerCase(Locale.ROOT);
        return Arrays.stream(extensions).anyMatch(name::endsWith);
    }
    private void scan() {
        try {
            if(roots) {var list=new ArrayList<Path>();FileSystems.getDefault().getRootDirectories().forEach(list::add);entries=list;}
            else try(var stream=Files.list(directory)) {
                entries=stream.filter(p->Files.isDirectory(p) || (mode!=Mode.FOLDER && Files.isRegularFile(p) && accepts(p)))
                        .sorted(Comparator.<Path,Boolean>comparing(p->!Files.isDirectory(p))
                                .thenComparing(p->p.getFileName().toString(),String.CASE_INSENSITIVE_ORDER)).toList();
            }
            page=Math.min(page,Math.max(0,(entries.size()-1)/rows()));
        } catch(IOException | SecurityException e) {entries=List.of();message="Cannot read folder: "+e.getMessage();}
    }
    private void navigate(Path p) {
        try {
            Path next=p.toAbsolutePath().normalize();
            if(!Files.isDirectory(next) || !Files.isReadable(next))throw new IOException("Folder is missing or unreadable");
            directory=next;location=next.toString();selection=null;roots=false;page=0;overwrite=false;message="";refresh();
        } catch(IOException | InvalidPathException | SecurityException e){message=e.getMessage();}
    }
    private void go() {
        try {
            String raw=location.trim();
            if(raw.equals("~") || raw.startsWith("~/") || raw.startsWith("~\\"))raw=System.getProperty("user.home")+raw.substring(1);
            Path p=Path.of(raw);if(!p.isAbsolute())p=directory.resolve(p);p=p.toAbsolutePath().normalize();
            if(Files.isDirectory(p)){navigate(p);return;}
            if(mode!=Mode.FOLDER && Files.isRegularFile(p) && accepts(p)) {
                Path file=p;navigate(file.getParent());selection=file;location=directory.toString();
                if(mode==Mode.SAVE)filename=file.getFileName().toString();refresh();return;
            }
            message="Path not found or unsupported.";
        } catch(InvalidPathException | SecurityException e){message="Invalid path: "+e.getMessage();}
    }
    private void button(String label,int x,int y,int w,Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(x,y,Math.max(18,w),20).build());
    }
    private void refresh(){clearWidgets();init();}
    private void select(Path p) {
        long now=System.currentTimeMillis();boolean twice=p.equals(lastClicked) && now-lastClick<400;
        lastClicked=p;lastClick=now;selection=p;overwrite=false;message="";
        if(twice && Files.isDirectory(p)){navigate(p);return;}
        if(twice && mode==Mode.OPEN && Files.isRegularFile(p)){accept();return;}
        if(mode==Mode.SAVE && Files.isRegularFile(p))filename=p.getFileName().toString();
        refresh();
    }
    private void accept() {
        try {
            Path result;
            if(mode==Mode.FOLDER) result=selection!=null && Files.isDirectory(selection)?selection:directory;
            else if(mode==Mode.OPEN) {
                if(selection==null){message="Select a file first.";return;}
                if(Files.isDirectory(selection)){navigate(selection);return;}
                if(!Files.isRegularFile(selection) || !accepts(selection)){message="Choose a supported file.";return;}
                result=selection;
            } else {
                String name=filename.trim();
                if(name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")) {
                    message="Enter a file name without folders.";return;
                }
                result=directory.resolve(name);
                if(!accepts(result)){message="Use a supported file extension.";return;}
                if(Files.exists(result) && !overwrite){overwrite=true;message="File exists. Press Replace to overwrite.";refresh();return;}
                if(Files.isDirectory(result)){message="That name is a folder.";return;}
            }
            lastDirectory=mode==Mode.FOLDER?result:result.getParent();
            selected.accept(result);
            if(minecraft.gui.screen()==this)minecraft.gui.setScreen(parent);
        } catch(InvalidPathException | SecurityException e){message="Cannot use path: "+e.getMessage();}
    }
    @Override protected void init() {
        scan();int x=x(),w=w();
        pathBox=new EditBox(font,x,26,w-56,20,Component.literal("Folder path"));
        pathBox.setMaxLength(4096);pathBox.setValue(location);pathBox.setResponder(s->location=s);addRenderableWidget(pathBox);
        button("Go",x+w-52,26,52,this::go);
        button("Up",x,50,48,()->{Path p=directory.getParent();if(p!=null)navigate(p);else {roots=true;selection=null;page=0;refresh();}});
        button("Drives",x+52,50,60,()->{roots=!roots;selection=null;page=0;message="";refresh();});
        button("<",x+116,50,32,()->{page=Math.max(0,page-1);refresh();});
        button(">",x+152,50,32,()->{page=Math.min(page+1,Math.max(0,(entries.size()-1)/rows()));refresh();});
        if(mode==Mode.FOLDER)button("Enter Folder",x+188,50,Math.min(100,w-188),()->{
            if(selection!=null && Files.isDirectory(selection))navigate(selection);else message="Select a folder to enter.";
        });
        for(int i=0;i<rows() && page*rows()+i<entries.size();i++) {
            Path p=entries.get(page*rows()+i);boolean dir=Files.isDirectory(p);
            String label=(p.equals(selection)?"> ":"")+(dir?"[Folder] ":"")+(p.getFileName()==null?p.toString():p.getFileName().toString());
            button(label,x,74+i*21,w,()->select(p));
        }
        if(mode==Mode.SAVE) {
            EditBox name=new EditBox(font,x,height-52,w,20,Component.literal("File name"));
            name.setMaxLength(255);name.setValue(filename);name.setResponder(s->{filename=s;overwrite=false;});addRenderableWidget(name);
        }
        button(mode==Mode.FOLDER?"Use Folder":mode==Mode.SAVE?(overwrite?"Replace":"Save"):"Open",x,height-26,(w-4)/2,this::accept);
        button("Cancel",x+(w-4)/2+4,height-26,(w-4)/2,this::onClose);
    }
    @Override public boolean keyPressed(KeyEvent e) {
        if((e.key()==257 || e.key()==335) && pathBox!=null && pathBox.isFocused()){go();return true;}
        return super.keyPressed(e);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        if(sy!=0){page=Math.max(0,Math.min(Math.max(0,(entries.size()-1)/rows()),page+(sy<0?1:-1)));refresh();return true;}
        return super.mouseScrolled(x,y,sx,sy);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20262D);g.text(font,getTitle(),x(),9,0xFFE8F0EA,false);
        String status=message.isEmpty()?(roots?"Select a drive":selection==null?"Select an entry or enter a path above.":selection.toString()):message;
        g.text(font,font.plainSubstrByWidth(status,w()),x(),height-(mode==Mode.SAVE?64:38),message.isEmpty()?0xFFB9C8C1:0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
