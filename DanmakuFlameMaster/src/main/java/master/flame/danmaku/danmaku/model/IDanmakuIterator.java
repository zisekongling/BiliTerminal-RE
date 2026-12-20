package master.flame.danmaku.danmaku.model;

import java.util.Iterator;

public interface IDanmakuIterator extends Iterator<BaseDanmaku> {

    public BaseDanmaku next();
    
    public boolean hasNext();
    
    public void reset();

    public void remove();
    
}
