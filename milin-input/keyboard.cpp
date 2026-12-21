// SPDX-License-Identifier: GPL-3.0-only
// Milin Input - MilinOS project
// Milin Input for Plasma 6. One non-focusing surface with two disjoint input regions.
// KWin's input interface is declared only for this executable in the desktop file.
#include <QtWidgets>
#include <QDBusConnectionInterface>
#include <QSocketNotifier>
#include <QDBusConnection>
#include <QDBusMessage>
#include <QDBusServiceWatcher>
#include <LayerShellQt/Window>
#include <linux/input.h>
#include <wayland-client.h>
#include "fake.h"
#include <map>
#include <optional>
#include <cmath>

using Layer=LayerShellQt::Window;
static org_kde_kwin_fake_input *input=nullptr;
static wl_display *display=nullptr;
static void global(void*,wl_registry *reg,uint32_t id,const char *name,uint32_t version){
    if(!strcmp(name,org_kde_kwin_fake_input_interface.name)&&version>=4)
        input=(org_kde_kwin_fake_input*)wl_registry_bind(reg,id,&org_kde_kwin_fake_input_interface,qMin(version,6u));
}
static void initInput(){
    display=wl_display_connect(nullptr);
    if(!display)qFatal("Wayland unavailable");
    static wl_registry_listener listener={global,[](void*,wl_registry*,uint32_t){}};
    auto reg=wl_display_get_registry(display);
    wl_registry_add_listener(reg,&listener,nullptr);
    wl_display_roundtrip(display);
    if(!input)qFatal("Milin Input needs KWin virtual input");
    org_kde_kwin_fake_input_authenticate(input,"Milin Input","Floating keyboard and touchpad");
    wl_display_roundtrip(display);
}
struct Device {
    void key(int code,int down){
        if(code>=BTN_LEFT)org_kde_kwin_fake_input_button(input,code,down);
        else org_kde_kwin_fake_input_keyboard_key(input,code,down);
        wl_display_flush(display);
    }
} keys,pointerDev;

enum {Track=1000,Partner,Lang,Symbols};
struct Button {QRectF r;QString label;int code;};
struct Finger {int code;QPointF last,start;bool moved=false;};
static int scalePct=110,opacity=70,bottomGap[2]={},sideGap[2]={};
static int pointerSpeed=100,edgeSpeed=100,scrollSpeed=100,mouseAngle=40,spacing=90;
static bool reverseScroll=false;
static const QString settingsService="org.milin.Input.Settings";
static QJsonObject preview;
static bool sym=false;
static QSet<int> mods;
static QTimer *modifierTimer;
static QSettings *prefs;
static void layoutAll();
static void drawAll();
static void releaseMiddleForClick();
void releaseMods(){
    modifierTimer->stop();
    for(int m:mods)keys.key(m,0);
    mods.clear();
}
class Panel:public QWidget {
public:
    bool right;
    int side=0,bottom=0;
    QVector<Button> buttons;
    std::map<int,Finger> held;
    QTimer repeat;
    int repeating=0;
    double s=1;
    // Coordinates below are relative to the visible keyboard, before scaling.
    static constexpr QPointF home{224,58};
    static constexpr double radius=104, inner=68, circle=32;
    static QPointF axis(){
        const double angle=qDegreesToRadians(double(mouseAngle));
        return {std::cos(angle),-std::sin(angle)};
    }
    // Shorter fingers rest toward the palm, perpendicular to the button axis.
    static QPointF buttonOffset(int dir){
        if(!dir)return {};
        const auto unit=axis();
        return QPointF(-unit.y(),unit.x())*9+unit*(spacing*dir);
    }
    bool middleLocked=false;
    void setMiddle(bool down){
        if(middleLocked==down)return;
        middleLocked=down;
        pointerDev.key(BTN_MIDDLE,down);
        update();
    }
    QTimer glide;
    QTimer revealMouse;
    bool mouseVisible()const{
        return driver && !revealMouse.isActive() && !recovering &&
            phase!=Scrolling && !(phase==Pending && scrollEligible);
    }
    void reportCursor(bool enabled=true){
        auto msg=QDBusMessage::createSignal("/org/milin/Input","org.milin.Input","CursorMode");
        // 0 closed, 1 idle, 2 pointing, 3 scrolling
        msg<<(!enabled?0:!driver?1:mouseVisible()?2:3);
        QDBusConnection::sessionBus().send(msg);
    }
    QElapsedTimer clock;
    QPointF velocity;
    void sendMotion(QPointF d){
        org_kde_kwin_fake_input_pointer_motion(input,wl_fixed_from_double(d.x()),wl_fixed_from_double(d.y()));
        wl_display_flush(display);
    }
    // Motion stays relative across the inner boundary. Edge propulsion fades in
    // without dropping a frame of finger travel or fighting a reversal.
    QPointF origin=home;
    void updateGlide(QPointF pos,QPointF delta){
        const auto v=local(pos)-origin;
        cursor=home+QPointF(qBound(-radius,v.x(),radius),qBound(-radius,v.y(),radius));
        // An edge already under the finger must not pull a selection sideways.
        const auto travel=(pos-firstBase)/s;
        auto speed=[&](double offset,double step,double along,double across){
            if(qAbs(offset)<=inner || std::copysign(1.,offset)*step < -.25)return 0.;
            if(phase==Dragging && (along*offset<=0 || qAbs(along)<qMax(6.,.5*qAbs(across))))return 0.;
            const double t=qMin(1.,(qAbs(offset)-inner)/(radius-inner));
            return std::copysign(210.*t+1020.*t*t,offset);
        };
        velocity={speed(v.x(),delta.x(),travel.x(),travel.y()),
                  speed(v.y(),delta.y(),travel.y(),travel.x())};
        const double magnitude=std::hypot(velocity.x(),velocity.y());
        if(magnitude>1230.)velocity*=1230./magnitude;
        velocity*=edgeSpeed/100.;
        if(velocity.isNull()){
            glide.stop();
        }else{
            if(!glide.isActive()){clock.start();glide.start();}
        }
    }
    void steer(QPointF pos,QPointF delta){
        if(!delta.isNull())sendMotion(delta*(1.38*pointerSpeed/100.));
        updateGlide(pos,delta);
        update();
    }
    enum Phase {Single,Pending,Scrolling,Dragging};
    Phase phase=Single;
    std::optional<int> partner;
    int candidate=0;
    QElapsedTimer driverLanding;
    static constexpr int pairWindowMs=180;
    bool scrollEligible=false;
    QPointF firstBase,secondBase;
    double lastScroll=0;
    bool recovering=false;
    // Continuous scrolling uses the same sign as a physical wheel dragged
    // toward the user: dragging fingers up moves page content upward.
    void beginPair(int id,QPointF pos,bool nearInTime=true){
        if(partner||!driver||id<0)return;
        firstBase=held.at(*driver).last;
        secondBase=pos;
        QPointF delta=local(pos)-cursor;
        const int dir=QPointF::dotProduct(delta,axis())<0?-1:1;
        candidate=QLineF(delta,buttonOffset(dir)).length()<=74?(dir<0?BTN_LEFT:BTN_RIGHT):0;
        scrollEligible=nearInTime && candidate!=BTN_LEFT &&
            driverLanding.isValid() && driverLanding.elapsed()<pairWindowMs &&
            pos.x()-firstBase.x()>=18*s;
        if(candidate && !scrollEligible)releaseMiddleForClick();
        partner=id;phase=Pending;glide.stop();
        revealMouse.stop();
        reportCursor();
        held[id]={Partner,pos,pos};
        lastScroll=0;update();
    }
    void processPair(){
        if(!driver||!partner||phase==Dragging)return;
        auto &a=held.at(*driver);
        auto &b=held.at(*partner);
        QPointF u=a.last-firstBase,v=b.last-secondBase;
        if(phase==Pending){
            const bool vertical=u.y()*v.y()>0 &&
                qAbs(u.y())>1.1*qAbs(u.x()) && qAbs(v.y())>1.1*qAbs(v.x());
            if(scrollEligible&&vertical&&qMin(qAbs(u.y()),qAbs(v.y()))>=6*s){
                phase=Scrolling;reportCursor();update();
            }else if(candidate && ((qAbs(u.x())>=9 && qAbs(u.x())>qAbs(u.y())*1.35) ||
                      (qAbs(u.y())>=20 && (!scrollEligible || qAbs(v.y())<3)))){
                phase=Dragging;
                recovering=false;
                reportCursor();
                b.code=candidate;
                releaseMiddleForClick();
                pointerDev.key(candidate,1);
                steer(a.last,u);update();return;
            }else return;
        }
        // Accumulate sub-notch movement. A finger swipe up moves content up.
        const double distance=(u.y()+v.y())*.5;
        const double stepDistance=1200./scrollSpeed;
        const int steps=int((lastScroll-distance)/stepDistance);
        if(steps){
            lastScroll-=steps*stepDistance;
            org_kde_kwin_fake_input_axis(input,0,wl_fixed_from_int(steps*(reverseScroll?-15:15)));
            wl_display_flush(display);
        }
    }
    void endPair(bool cancel){
        if(!partner)return;
        auto &b=held.at(*partner);
        // Measure tap drift in keyboard units, regardless of scale or direction.
        const double tapSlop=16.*s;
        if(phase==Dragging)pointerDev.key(candidate,0);
        else if(!cancel&&phase==Pending&&candidate&&
                QLineF(held.at(*driver).last,firstBase).length()<tapSlop&&
                QLineF(b.last,secondBase).length()<tapSlop){
            releaseMiddleForClick();
            pointerDev.key(candidate,1);pointerDev.key(candidate,0);
        }
        if(phase==Scrolling){
            // Report the final state after lifting the contact.
            // The middle finger can lift later. Do not replay its scroll as mouse travel.
            auto &a=held.at(*driver);
            origin=local(a.last);cursor=home;
            a.start=a.last;a.moved=false;recovering=true;
        }
        b.code=0;partner.reset();phase=Single;candidate=0;
    }
    int head=0;
    std::optional<int> driver;
    QPointF cursor=home;
    QPointF local(QPointF pos)const{return (pos-QPointF(0,head))/s;}
    bool starts(QPointF pos)const{return right&&!driver&&QLineF(home,local(pos)).length()<=48;}
    bool pressed(int code)const{
        for(const auto &[id,f]:held)if(f.code==code)return true;
        return false;
    }
    QRegion hitRegion()const{
        QRect base=geometry().adjusted(0,head,0,0);
        auto disk=[&](QPointF c,double rad){
            QPoint center=base.topLeft()+(c*s).toPoint();
            int r=qRound(rad*s);
            return QRegion(QRect(center-QPoint(r,r),QSize(2*r,2*r)),QRegion::Ellipse);
        };
        QRegion region(base.adjusted(0,qRound(108*s),0,0));
        if(!right)return region;
        if(!driver)return region|disk(home,48);
        const int extent=qCeil((radius+circle+3)*s);
        for(int dir:{-1,0,1}){
            QPoint center=base.topLeft()+((home+buttonOffset(dir))*s).toPoint();
            region|=QRect(center-QPoint(extent,extent),QSize(2*extent,2*extent));
        }
        return region;
    }
    static void fingerprint(QPainter &p,QPointF center,double r,bool active){
        // One vector glyph for both sizes. Keep the touch geometry independent.
        p.save();
        p.translate(center);
        p.scale(r/32.,r/32.);
        p.rotate(-mouseAngle);
        p.setBrush(Qt::NoBrush);
        auto ink=[&](QColor color){p.setPen(QPen(color,2.15,Qt::SolidLine,Qt::RoundCap,Qt::RoundJoin));};
        ink(active?QColor("#c0f9f0"):QColor("#94ccff"));
        QPainterPath outer;
        outer.moveTo(-14,-14);
        outer.cubicTo(-7,-21,5,-22,13,-15);
        outer.moveTo(-19,5);
        outer.cubicTo(-19,1,-20,-4,-17,-9);
        outer.moveTo(17,-10);
        outer.cubicTo(21,-3,17,1,20,7);
        outer.moveTo(-16,12);
        outer.cubicTo(-11,4,-18,-4,-11,-11);
        outer.cubicTo(-3,-19,10,-16,13,-6);
        outer.cubicTo(15,0,12,5,16,12);
        p.drawPath(outer);
        ink(active?QColor("#ffffff"):QColor("#e0f3ff"));
        QPainterPath ridges;
        ridges.moveTo(-12,16);
        ridges.cubicTo(-8,10,-10,5,-9,-1);
        ridges.moveTo(-8,-6);
        ridges.cubicTo(-3,-14,9,-11,9,-1);
        ridges.cubicTo(9,6,9,11,12,16);
        ridges.moveTo(-7,19);
        ridges.cubicTo(-4,12,-5,5,-4.5,-1);
        ridges.cubicTo(-4.5,-7,4.5,-7,4.5,-1);
        ridges.cubicTo(4.5,3,4,6,5,10);
        ridges.moveTo(6,15);
        ridges.lineTo(7.5,19);
        p.drawPath(ridges);
        ink(active?QColor("#aeffec"):QColor("#75ead7"));
        QPainterPath core;
        core.moveTo(0,-.5);
        core.cubicTo(0,7,-.5,14,1,20);
        p.drawPath(core);
        p.restore();
    }
    void paintMouse(QPainter &p){
        p.save();
        p.setBrush(Qt::NoBrush);
        // A dark keyline keeps both boundaries visible on light documents.
        for(bool outer:{false,true}){
            const double r=outer?radius:inner;
            auto style=outer?Qt::DashLine:Qt::SolidLine;
            for(bool shadow:{true,false}){
                QPen pen(shadow?QColor(9,28,48,170):QColor(outer?"#61e2d1":"#a1ccff"),shadow?3.:1.65,style);
                if(outer)pen.setDashPattern({12/pen.widthF(),8/pen.widthF()});
                p.setPen(pen);p.drawRect(QRectF(home-QPointF(r,r),QSizeF(2*r,2*r)));
            }
        }
        p.setPen(QPen(QColor(16,50,70,160),9,Qt::SolidLine,Qt::RoundCap));
        for(int dir:{-1,1})p.drawLine(cursor,cursor+buttonOffset(dir));
        p.setPen(QPen(QColor("#78ebd5"),3));
        for(int dir:{-1,1})p.drawLine(cursor,cursor+buttonOffset(dir));
        for(int dir:{-1,0,1}){
            QPointF at=cursor+buttonOffset(dir);
            bool down=dir==0||pressed(dir<0?BTN_LEFT:BTN_RIGHT)||(phase==Pending&&candidate==(dir<0?BTN_LEFT:BTN_RIGHT));
            p.setPen(QPen(QColor("#85f2dc"),2.4));
            p.setBrush(down?QColor(14,142,135,220):QColor(22,44,69,204));
            p.drawEllipse(at,circle,circle);
            if(!dir){fingerprint(p,at,circle,true);continue;}
            p.setPen(Qt::white);
            auto font=p.font();font.setPixelSize(18);p.setFont(font);
            p.drawText(QRectF(at.x()-26,at.y()-18,52,36),Qt::AlignCenter,dir<0?"左":"右");
        }
        p.restore();
    }
    Panel(bool r,QWidget *parent):QWidget(parent),right(r){

        // Let both contacts arrive before drawing the pointer or its guides.
        revealMouse.setSingleShot(true);
        connect(&revealMouse,&QTimer::timeout,this,[this]{reportCursor();update();});
        glide.setInterval(8);
        glide.setTimerType(Qt::PreciseTimer);
        connect(&glide,&QTimer::timeout,this,[this](){
            if(driver)sendMotion(velocity*(qMin<qint64>(clock.restart(),35)/1000.));
        });
        setAttribute(Qt::WA_TransparentForMouseEvents);
        setFocusPolicy(Qt::NoFocus);
        connect(&repeat,&QTimer::timeout,this,[this](){
            keys.key(repeating,1);keys.key(repeating,0);repeat.start(65);
        });
    }
    void arrange(){
        auto screen=QGuiApplication::primaryScreen()->geometry().size();
        side=qBound(0,sideGap[right],qMax(0,screen.width()/2-340));
        bottom=qBound(0,bottomGap[right],qMax(0,screen.height()-430));
        s=qMin(scalePct/100.,qMin((screen.width()/2.-side-4)/448.,(screen.height()-bottom-90)/383.));
        s=qMax(.42,s);
        head=right?qMin(qRound(156*s),qMax(0,screen.height()-bottom-qRound(383*s)-90)):0;
        QSize sz(qRound(448*s),qRound(383*s)+head);
        setFixedSize(sz);
        make();
        update();
    }
    void make(){
        buttons.clear();
        auto add=[this](double x,double y,double w,double h,QString t,int c){
            buttons.push_back({QRectF(x,y,w,h),t,c});
        };
        if(right)add(176,10,96,96,"中指",Track);
        static const int leftKeys[][6]={{KEY_ESC,2,3,4,5,6},{KEY_TAB,16,17,18,19,20},{KEY_LEFTCTRL,30,31,32,33,34},{KEY_LEFTSHIFT,44,45,46,47,48},{BTN_MIDDLE,KEY_LEFTALT,Lang,Symbols,KEY_SPACE}};
        static const int rightKeys[][6]={{7,8,9,10,11,14},{21,22,23,24,25,43},{35,36,37,38,39,28},{49,50,51,52,53,KEY_LEFTSHIFT},{KEY_SPACE,105,103,108,106}};
        QStringList lines=right?QStringList{"6 7 8 9 0 ⌫","Y U I O P \\","H J K L ; ↵","N M , . / ⇧","空格 ← ↑ ↓ →"}:
            QStringList{"Esc 1 2 3 4 5","Tab Q W E R T","Ctrl A S D F G","⇧ Z X C V B","中键 Alt 中/英 符 空格"};
        static const int sl[][6]={{1,2,3,4,5,6},{15,41,12,13,26,27},{29,39,40,43,51,52},{42,44,45,46,47,48}};
        static const int sr[][6]={{7,8,9,10,11,14},{41,12,13,26,27,43},{39,40,51,52,53,28},{49,50,51,52,53,42}};
        if(sym)lines=right?QStringList{"^ & * ( ) ⌫","~ _ + { } |",": \" < > ? ↵","N M , . / ⇧","空格 ← ↑ ↓ →"}:
            QStringList{"Esc ! @ # $ %","Tab ` - = [ ]","Ctrl ; ' \\ , .","⇧ Z X C V B","中键 Alt 中/英 ABC 空格"};
        for(int i=0;i<5;i++){
            auto labels=lines[i].split(' ');
            double x=10;
            for(int j=0;j<labels.size();j++){
                int c=right?rightKeys[i][j]:leftKeys[i][j];
                if(sym&&i<3){
                    c=right?sr[i][j]:sl[i][j];
                    if((i==0&&c>=2&&c<=11)||(right&&i>0&&c!=28))c+=2000;
                }
                static constexpr int bottomWidths[]={46,68,78,62,150};
                double w=i!=4?434./6-6:(right?(j==0?132:68):bottomWidths[j]);
                add(x,116+52*i,w,46,labels[j],c);x+=w+6;
            }
        }
    }
    void paintEvent(QPaintEvent*)override{
        make();
        QPainter p(this);p.translate(0,head);p.scale(s,s);p.setRenderHint(QPainter::Antialiasing);
        p.setPen(QColor(255,255,255,55));p.setBrush(QColor(12,18,31,opacity*2));p.drawRoundedRect(QRectF(0,108,448,275),20,20);
        for(auto &b:buttons){
            int c=b.code;
            bool on=mods.contains(c)||(c==Symbols&&sym);
            for(auto &[i,f]:held)if(f.code==c)on=true;
            
            if(c==BTN_MIDDLE){
                p.setBrush(middleLocked?QColor("#087c71"):QColor(46,69,97,195));
                p.setPen(QPen(middleLocked?QColor("#72ffdf"):QColor("#96bbdf"),1.5));
                p.drawRoundedRect(b.r,8,8);
                QFont font("Noto Sans CJK SC");font.setPixelSize(15);p.setFont(font);
                p.setPen(Qt::white);p.drawText(b.r,Qt::AlignCenter,middleLocked?"锁定":"中键");
                continue;
            }
            if(c==Track){
                if(mouseVisible())continue;
                const auto center=b.r.center();
                constexpr double r=46;
                QLinearGradient face(center-QPointF(0,r),center+QPointF(0,r));
                face.setColorAt(0,QColor(45,78,116,226));
                face.setColorAt(1,QColor(19,42,68,224));
                p.setPen(QPen(QColor("#92c9fa"),1.7));
                p.setBrush(face);
                p.drawEllipse(center,r,r);
                fingerprint(p,center,r,false);
                continue;
            }
            QColor bg=on?QColor("#3377c5"):c==KEY_ENTER||c==Lang?QColor(36,84,137):QColor(60,72,90);
            bg.setAlpha(opacity*2);p.setBrush(bg);p.setPen(QColor(201,226,255,42));
            p.drawRoundedRect(b.r,11,11);
            QFont font("Noto Sans CJK SC");font.setPixelSize((b.label.size()>1?17:22));
            p.setFont(font);p.setPen(QColor("#f5f9ff"));
            p.drawText(b.r,Qt::AlignCenter,b.label);
        }
        if(mouseVisible())paintMouse(p);
    }
    void press(int id,QPointF pos){
        auto point=local(pos);
        if(driver){beginPair(id,pos);return;}
        if(id!=-1&&starts(pos)){
            repeat.stop();driver=id;origin=home;cursor=point;recovering=false;
            driverLanding.start();
            revealMouse.start(70);
            held[id]={Track,pos,pos};reportCursor();
            // Switch KWin out of touch-only mode without displacing the pointer.
            sendMotion(QPointF{});
            update();return;
        }
        for(auto b:buttons)if(b.r.contains(point)){
            int c=b.code;
            if(c==Track||(c==BTN_MIDDLE&&id==-1))return;
            if(modifierTimer->isActive()){releaseMods();drawAll();}
            if(c==BTN_MIDDLE&&pressed(c))return;
            held[id]={c,pos,pos};update();
            if(c==BTN_MIDDLE)return;
            if(c==Symbols){sym=!sym;drawAll();return;}
            if(c==Lang){releaseMods();QProcess::startDetached("/usr/bin/fcitx5-remote",{"-t"});drawAll();return;}
            if(c==KEY_LEFTSHIFT||c==KEY_LEFTCTRL||c==KEY_LEFTALT){
                if(mods.remove(c))keys.key(c,0);else {mods.insert(c);keys.key(c,1);}
                drawAll();return;
            }
            if(c>=2000){if(!mods.contains(KEY_LEFTSHIFT))keys.key(KEY_LEFTSHIFT,1);c-=2000;}
            keys.key(c,1);keys.key(c,0);
            if(b.code>=2000)keys.key(KEY_LEFTSHIFT,0);
            // Allow the input method to forward a shortcut before lifting its modifier.
            if(!mods.isEmpty())modifierTimer->start(85);
            if(c==KEY_BACKSPACE||c==KEY_SPACE||c>=KEY_UP){repeating=c;repeat.start(450);}
            return;
        }
    }
    void motion(int id,QPointF pos){
        if(!held.count(id))return;
        auto &f=held.at(id);
        if(pos==f.last)return;
        if(!f.moved&&!partner&&(pos-f.start).manhattanLength()<(recovering?7:1.5))return;
        if(recovering&&f.code==Track&&!f.moved){
            // Ignore small release drift rather than jumping by the dead zone.
            f.last=pos;recovering=false;
            reportCursor();
        }
        f.moved=true;
        auto d=pos-f.last;f.last=pos;
        if(f.code==Track&&(!partner||phase==Dragging))steer(pos,d);
    }
    void lift(int id,QPointF pos,bool cancel=false){
        if(!held.count(id))return;
        bool mouseContact=partner==id||driver==id;
        if(mouseContact)endPair(cancel);
        auto f=held.at(id);held.erase(id);
        if(f.code==BTN_LEFT||f.code==BTN_RIGHT)pointerDev.key(f.code,0);
        if(f.code==BTN_MIDDLE&&!cancel&&(pos-f.start).manhattanLength()<20*s)setMiddle(!middleLocked);
        if(f.code==repeating)repeat.stop();
        if(driver==id){
            revealMouse.stop();
            glide.stop();driver.reset();cursor=home;
        }
        if(mouseContact)reportCursor();
        update();
    }
};
class Overlay:public QWidget {
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "org.milin.Input")
    Q_SLOT void previewSettings(QString json){
        preview=QJsonDocument::fromJson(json.toUtf8()).object();
        layoutAll();
    }
    QHash<int,QPointF> routed;
    Q_SLOT void mouseTouch(int action,int id,double x,double y){
        const QPointF pos{x,y};
        if(action==0){
            routed.insert(id,pos);
            down(id,pos);
        }else if(action==3){
            for(int contact:routed.keys())up(contact,routed.take(contact),true);
        }else if(routed.contains(id)){
            if(action==1){
                routed[id]=pos;
                movePoint(id,pos);
                right.processPair();
            }else{
                up(id,routed.take(id));
            }
        }
    }
    Layer *layer;
    QVariantAnimation slide;
    qreal shown=0;
    bool opening=false;
    QTimer announce, lease;
    void positionPanels(){
        // The layer ends at the taskbar. Move both children together and let
        // the layer clip their lower edges, even with custom bottom gaps.
        int travel=0;
        for(auto panel:{&left,&right})
            travel=qMax(travel,panel->bottom+panel->height()-panel->head);
        const int dy=qRound((1-shown)*travel);
        left.move(left.side,height()-left.bottom-left.height()+dy);
        right.move(width()-right.width()-right.side,height()-right.bottom-right.height()+dy);
        refreshMask();
    }
    void animate(){
        slide.stop();
        const qreal target=opening?1.:0.;
        const qreal from=shown;
        QSignalBlocker block(&slide);
        slide.setCurrentTime(0);
        slide.setStartValue(from);
        slide.setEndValue(target);
        slide.setDuration(qMax(1,qRound((opening?145:115)*qAbs(target-from))));
        slide.setEasingCurve(QEasingCurve::OutCubic);
        block.unblock();
        slide.start();
    }
    // A contact keeps its initial target even when it slides outside the panel.
    std::map<int,Panel*> active;
    // An off-circle touch can arrive one or more frames before the driver.
    std::optional<int> waiting;
    QPointF waitingPos, waitingStart;
    QElapsedTimer waitingLanding;
    void down(int id,QPointF pos){
        if(!opening||shown<1||active.count(id))return;
        if(right.driver && id>=0){
            right.beginPair(id,pos-right.pos());
            if(right.partner==id){
                active[id]=&right;
                refreshMask();
            }
            return;
        }
        for(auto p:{&left,&right}){
            if(!p->geometry().contains(pos.toPoint()))continue;
            p->press(id,pos-p->pos());
            if(!p->held.count(id)){
                if(id>=0&&p==&right&&!right.driver&&right.local(pos-right.pos()).y()<108){
                    waiting=id;waitingStart=waitingPos=pos;waitingLanding.start();
                }
                return;
            }
            active[id]=p;
            if(right.driver==id){
                if(waiting&&*waiting!=id){
                    const bool recent=waitingLanding.elapsed()<Panel::pairWindowMs &&
                        QLineF(waitingStart,waitingPos).length()<18;
                    right.beginPair(*waiting,waitingPos-right.pos(),recent);
                    active[*waiting]=&right;
                    waiting.reset();
                }
                refreshMask();
            }
            return;
        }
    }
    void movePoint(int id,QPointF pos){
        if(waiting==id)waitingPos=pos;
        if(auto it=active.find(id);it!=active.end())
            it->second->motion(id,pos-it->second->pos());
    }
    void up(int id,QPointF pos,bool cancel=false){
        if(waiting==id)waiting.reset();
        if(auto it=active.find(id);it!=active.end()){
            bool reset=right.driver==id;
            bool paired=right.partner==id;
            // While steering, defer a possible left-panel key until it is clear
            // this was a tap rather than the second contact of a scroll.
            const bool keyTap=paired&&!cancel&&right.phase==Panel::Pending&&
                left.hitRegion().contains(pos.toPoint())&&
                (pos-right.pos()-right.secondBase).manhattanLength()<10&&
                (right.held.at(*right.driver).last-right.firstBase).manhattanLength()<10;
            it->second->lift(id,pos-it->second->pos(),cancel);
            if(keyTap){
                left.press(id,pos-left.pos());
                left.lift(id,pos-left.pos());
            }
            if(reset){
                // Clear the expanded area in the backing store before reducing its mask.
                right.repaint();
                QTimer::singleShot(50,this,[this](){if(!right.driver)refreshMask();});
            }
            if(paired)refreshMask();
            active.erase(it);
        }
    }
public:
    Panel left{false,this},right{true,this};
    Overlay():QWidget(nullptr,Qt::FramelessWindowHint|Qt::WindowDoesNotAcceptFocus){
        auto bus=QDBusConnection::sessionBus();
        bus.connect(settingsService,"/org/milin/Input","org.milin.Input","Preview",
                    this,SLOT(previewSettings(QString)));
        auto *watcher=new QDBusServiceWatcher(settingsService,bus,
            QDBusServiceWatcher::WatchForUnregistration,this);
        connect(watcher,&QDBusServiceWatcher::serviceUnregistered,this,[]{
            preview={};
            layoutAll();
        });
        QDBusConnection::sessionBus().connect("org.kde.KWin","/org/milin/Input",
            "org.milin.Input","MouseTouch",this,SLOT(mouseTouch(int,int,double,double)));
        setAttribute(Qt::WA_TranslucentBackground);
        setAttribute(Qt::WA_AcceptTouchEvents);
        setFocusPolicy(Qt::NoFocus);
        connect(&slide,&QVariantAnimation::valueChanged,this,[this](const QVariant &v){
            shown=v.toReal();
            positionPanels();
        });
        connect(&announce,&QTimer::timeout,this,[this]{announceCircle();});
        connect(&lease,&QTimer::timeout,this,[this]{right.reportCursor();});
        connect(&slide,&QVariantAnimation::finished,this,[this]{
            if(!opening){
                repaint();
                hide();
                right.reportCursor(false);
                return;
            }
            announceCircle();
        });
        setWindowTitle("Milin Input");
        winId();
        layer=Layer::get(windowHandle());
        layer->setLayer(Layer::LayerOverlay);
        layer->setScope("milin-input");
        layer->setActivateOnShow(false);
        layer->setExclusiveZone(0);
        layer->setKeyboardInteractivity(Layer::KeyboardInteractivityNone);
        layer->setAnchors(Layer::Anchors(Layer::AnchorBottom)|Layer::AnchorLeft);
    }
    Q_SCRIPTABLE Q_SLOT void toggle(){
        opening=!opening;
        if(opening){
            show();
            right.reportCursor();
            lease.start(350);
            announce.start(3000);
        }else{
            lease.stop();
            announce.stop();
            cancelAll();
            releaseMods();
            sym=false;
            drawAll();
            announceCircle(false);
        }
        animate();
    }
    void announceCircle(bool visible=true){
        visible=visible&&opening&&shown==1;
        const auto p=right.pos()+QPointF(0,right.head)+Panel::home*right.s;
        auto signal=QDBusMessage::createSignal("/org/milin/Input","org.milin.Input","Circle");
        signal<<p.x()<<p.y()<<(visible?48.*right.s:0.);
        QDBusConnection::sessionBus().send(signal);
        auto ready=QDBusMessage::createSignal("/org/milin/Input","org.milin.Input","MouseRegion");
        ready<<p.x()<<p.y()<<(visible?48.*right.s:0.);
        QDBusConnection::sessionBus().send(ready);
    }
    void refreshMask(){
        QRegion visible=(left.hitRegion()|right.hitRegion()).intersected(rect());
        // An empty QWidget mask would make the whole window accept input.
        // Keep QWidget painting unclipped so old pixels clear as the panel moves.
        windowHandle()->setMask(visible.isEmpty()?QRegion(-2,-2,1,1):visible);
        right.update();
    }
    void cancelAll(){
        routed.clear();
        waiting.reset();
        while(!active.empty())up(active.begin()->first,{},true);
        left.repeat.stop();right.repeat.stop();left.setMiddle(false);
    }
    void arrange(){
        cancelAll();
        left.arrange();right.arrange();
        const int w=QGuiApplication::primaryScreen()->size().width();
        const int h=QGuiApplication::primaryScreen()->size().height();
        setFixedSize(w,h);
        layer->setDesiredSize(size());
        positionPanels();
        announceCircle();
        update();
    }
    bool event(QEvent*e)override{
        switch(e->type()){
        case QEvent::TouchCancel:cancelAll();return true;
        case QEvent::TouchBegin:case QEvent::TouchUpdate:case QEvent::TouchEnd:{
            const auto &points=static_cast<QTouchEvent*>(e)->points();
            for(const auto &pt:points)if(pt.state()==QEventPoint::Pressed&&right.starts(pt.position()-right.pos()))down(pt.id(),pt.position());
            for(const auto &pt:points)if(pt.state()==QEventPoint::Pressed)down(pt.id(),pt.position());
            for(const auto &pt:points)if(pt.state()==QEventPoint::Updated)movePoint(pt.id(),pt.position());
            right.processPair();
            for(const auto &pt:points)if(pt.state()==QEventPoint::Released)up(pt.id(),pt.position());
            e->accept();return true;
        }
        default:return QWidget::event(e);
        }
    }
    void mousePressEvent(QMouseEvent*e)override{if(e->button()==Qt::LeftButton)down(-1,e->position());}
    void mouseMoveEvent(QMouseEvent*e)override{movePoint(-1,e->position());}
    void mouseReleaseEvent(QMouseEvent*e)override{up(-1,e->position());}
};
static Overlay *overlay;
#include "keyboard.moc"
static Panel *leftPanel,*rightPanel;
static void releaseMiddleForClick(){
    // A held middle button can keep pointer focus on the previous window.
    if(leftPanel)leftPanel->setMiddle(false);
}
static void drawAll(){leftPanel->update();rightPanel->update();}
static const char *posKeys[]={"leftGap","leftBottom","rightGap","rightBottom"};
struct Setting {
    const char *key;
    const char *label;
    int low,high,initial;
    int *target;
    const char *suffix="%";
};
static const Setting sliders[]={
    {"scale","按键大小",75,135,110,&scalePct},
    {"opacity","背景深浅",45,100,70,&opacity},
    {"pointerSpeed","指针速度",40,200,100,&pointerSpeed},
    {"edgeSpeed","边缘续移速度",0,180,100,&edgeSpeed},
    {"angle","三指倾角",30,50,40,&mouseAngle,"°"},
    {"spacing","按键中心间距",74,94,90,&spacing," px"},
    {"scrollSpeed","滚动速度",50,200,100,&scrollSpeed}
};
static void layoutAll(){
    prefs->sync();
    auto value=[](const char *key,int fallback){
        if(preview.contains(key))return preview.value(key).toInt(fallback);
        bool valid=false;
        int result=prefs->value(key,fallback).toInt(&valid);
        return valid?result:fallback;
    };
    for(int i=0;i<2;i++){
        sideGap[i]=value(posKeys[2*i],0);
        bottomGap[i]=value(posKeys[2*i+1],0);
    }
    for(const auto &setting:sliders)
        *setting.target=qBound(setting.low,value(setting.key,setting.initial),setting.high);
    reverseScroll=value("reverseScroll",0)!=0;
    overlay->arrange();
}
static int showSettings(QSettings &cfg){
    auto bus=QDBusConnection::sessionBus();
    if(bus.isConnected()&&!bus.registerService(settingsService)){
        QMessageBox::information(nullptr,"米粒键盘","请切换到已打开的键盘设置窗口。");
        return 0;
    }
    QDialog dlg;
    dlg.setWindowTitle("米粒键盘设置");
    dlg.setWindowIcon(QIcon::fromTheme("preferences-desktop-keyboard"));
    dlg.setMinimumWidth(522);
    dlg.setStyleSheet(R"(
        QTabWidget::pane { border: none; }
        QTabBar::tab { padding: 12px 22px; border-bottom: 3px solid transparent; }
        QTabBar::tab:selected { color: palette(highlight); border-bottom-color: palette(highlight); font-weight: bold; }
        QTabBar::tab:hover { background: rgba(90,150,220,20); }
        QSlider { min-height: 38px; }
        QSlider::groove:horizontal { height: 6px; border-radius: 3px; background: rgba(125,145,170,65); }
        QSlider::sub-page:horizontal { background: #368be5; border-radius: 3px; }
        QSlider::handle:horizontal { background: #388de8; border: 2px solid white; width: 17px; margin: -8px 0; border-radius: 10px; }
        QSpinBox, QPushButton { min-height: 34px; }
        QCheckBox::indicator { width: 20px; height: 20px; }
        QListWidget { border: 1px solid rgba(125,145,170,80); border-radius: 8px; }
        QListWidget::item { padding: 7px 12px; }
        QPushButton#saveSettings { background: #216ac4; color: white; border: none; border-radius: 6px; padding: 3px 18px; }
        QPushButton#saveSettings:pressed { background: #18579f; }
    )");
    auto *box=new QVBoxLayout(&dlg);
    box->setContentsMargins(18,16,18,16);
    box->setSpacing(14);
    auto *tabs=new QTabWidget;
    box->addWidget(tabs);
    auto page=[&](QString title){
        auto *widget=new QWidget;
        tabs->addTab(widget,title);
        auto *layout=new QVBoxLayout(widget);
        layout->setContentsMargins(18,16,18,14);
        layout->setSpacing(10);
        return layout;
    };
    auto *appearance=page("键盘布局");
    auto *mouse=page("三指鼠标");
    auto *wheel=page("双指滚动");
    QJsonObject draft;
    QTimer delay;
    delay.setSingleShot(true);
    delay.setInterval(45);
    QObject::connect(&delay,&QTimer::timeout,&dlg,[&]{
        auto msg=QDBusMessage::createSignal("/org/milin/Input","org.milin.Input","Preview");
        msg<<QString::fromUtf8(QJsonDocument(draft).toJson(QJsonDocument::Compact));
        bus.send(msg);
    });
    auto changed=[&](QString key,int n){
        draft[key]=n;
        delay.start();
    };
    for(const auto &setting:sliders){
        auto *row=new QHBoxLayout;
        auto *layout=setting.target==&scrollSpeed?wheel:
            (setting.target==&scalePct||setting.target==&opacity?appearance:mouse);
        layout->addLayout(row);
        auto *label=new QLabel(setting.label);
        label->setMinimumWidth(108);
        row->addWidget(label);
        auto *slider=new QSlider(Qt::Horizontal);
        slider->setObjectName(setting.key);
        slider->setAccessibleName(setting.label);
        slider->setRange(setting.low,setting.high);
        slider->setValue(cfg.value(setting.key,setting.initial).toInt());
        slider->setProperty("defaultValue",setting.initial);
        row->addWidget(slider,1);
        auto *number=new QLabel;
        number->setMinimumWidth(65);
        number->setAlignment(Qt::AlignRight|Qt::AlignVCenter);
        row->addWidget(number);
        auto refresh=[&,setting,number](int n){
            number->setText(n==0?"关闭":QString::number(n)+setting.suffix);
            changed(setting.key,n);
        };
        QObject::connect(slider,&QSlider::valueChanged,&dlg,refresh);
        refresh(slider->value());
    }
    auto *grid=new QGridLayout;
    appearance->addLayout(grid);
    grid->addWidget(new QLabel("距屏幕侧边"),0,1);
    grid->addWidget(new QLabel("距任务栏"),0,2);
    const QSize screen=QGuiApplication::primaryScreen()->size();
    for(int i=0;i<4;i++){
        QString side=i<2?"左键盘":"右键盘";
        if(i%2==0)grid->addWidget(new QLabel(side),1+i/2,0);
        auto *gap=new QSpinBox;
        gap->setObjectName(posKeys[i]);
        gap->setAccessibleName(side+(i%2?"距任务栏":"距屏幕侧边"));
        gap->setRange(0,qMax(0,i%2?screen.height()-430:screen.width()/2-340));
        gap->setSuffix(" px");
        gap->setSingleStep(5);
        gap->setValue(cfg.value(posKeys[i],0).toInt());
        draft[posKeys[i]]=gap->value();
        QObject::connect(gap,&QSpinBox::valueChanged,&dlg,[&,i](int n){changed(posKeys[i],n);});
        grid->addWidget(gap,1+i/2,1+i%2);
    }
    auto *edges=new QPushButton("贴紧两侧和任务栏");
    appearance->addWidget(edges);
    QObject::connect(edges,&QPushButton::clicked,&dlg,[&]{
        for(auto *gap:tabs->findChildren<QSpinBox*>())gap->setValue(0);
    });
    mouse->addWidget(new QLabel("中指放在指纹上，食指点左键，无名指点右键。"));
    mouse->addWidget(new QLabel("滑出内框可持续移动指针。速度调到最左端可关闭。"));
    auto *reverse=new QCheckBox("反转滚动方向");
    reverse->setChecked(cfg.value("reverseScroll",0).toInt()!=0);
    draft["reverseScroll"]=int(reverse->isChecked());
    QObject::connect(reverse,&QCheckBox::toggled,&dlg,[&](bool on){changed("reverseScroll",on);});
    wheel->addWidget(reverse);
    wheel->addWidget(new QLabel("中指按住指纹，无名指同时落在右侧，两指一起上下滑动。"));
    auto *trial=new QListWidget;
    trial->setVerticalScrollMode(QAbstractItemView::ScrollPerPixel);
    trial->setSelectionMode(QAbstractItemView::NoSelection);
    for(int i=1;i<=60;i++)trial->addItem(QString("滚动试用    ·    %1").arg(i,2,10,QChar('0')));
    wheel->addWidget(trial,1);
    QObject::connect(tabs,&QTabWidget::currentChanged,&dlg,[trial](int i){
        if(i==2)trial->scrollToItem(trial->item(29),QAbstractItemView::PositionAtCenter);
    });
    auto *actions=new QDialogButtonBox(QDialogButtonBox::Save|QDialogButtonBox::Cancel);
    auto *reset=actions->addButton("恢复默认",QDialogButtonBox::ResetRole);
    auto *toggle=actions->addButton("显示 / 收起键盘",QDialogButtonBox::ActionRole);
    actions->button(QDialogButtonBox::Save)->setObjectName("saveSettings");
    actions->button(QDialogButtonBox::Save)->setIcon(QIcon());
    actions->button(QDialogButtonBox::Save)->setText("保存");
    actions->button(QDialogButtonBox::Cancel)->setText("取消");
    actions->button(QDialogButtonBox::Save)->setDefault(true);
    box->addWidget(actions);
    QObject::connect(toggle,&QPushButton::clicked,&dlg,[&]{
        QProcess::startDetached(QCoreApplication::applicationFilePath(),QStringList{});
    });
    QDBusServiceWatcher keyboard("org.milin.Input",bus,QDBusServiceWatcher::WatchForRegistration,&dlg);
    QObject::connect(&keyboard,&QDBusServiceWatcher::serviceRegistered,&dlg,[&]{delay.start(250);});
    QObject::connect(reset,&QPushButton::clicked,&dlg,[&]{
        for(auto *s:tabs->findChildren<QSlider*>())s->setValue(s->property("defaultValue").toInt());
        edges->click();
        reverse->setChecked(false);
    });
    QObject::connect(actions,&QDialogButtonBox::accepted,&dlg,[&]{
        for(auto it=draft.begin();it!=draft.end();++it)cfg.setValue(it.key(),it.value().toInt());
        cfg.sync();
        if(cfg.status()==QSettings::NoError)dlg.accept();
        else QMessageBox::warning(&dlg,"保存失败","请检查键盘配置文件的写入权限。");
    });
    QObject::connect(actions,&QDialogButtonBox::rejected,&dlg,&QDialog::reject);
    delay.stop();
    dlg.exec();
    bus.unregisterService(settingsService);
    return 0;
}
int main(int argc,char**argv){
    // Let Plasma's executable data source finish immediately so it can be clicked again.
    if(argc==1 || (argc==2 && !strcmp(argv[1],"--preload"))){
        QCoreApplication launcher(argc,argv);
        const bool preload=argc>1;
        auto bus=QDBusConnection::sessionBus();
        if(bus.isConnected() && bus.interface()->isServiceRegistered("org.milin.Input").value()){
            if(preload)return 0;
            auto call=QDBusMessage::createMethodCall("org.milin.Input","/org/milin/Input","org.milin.Input","toggle");
            if(bus.call(call).type()==QDBusMessage::ReplyMessage)return 0;
        }
        QProcess child;
        child.setProgram(QCoreApplication::applicationFilePath());
        child.setArguments({preload?"--warm":"--panel"});
        child.setStandardOutputFile(QProcess::nullDevice());
        child.setStandardErrorFile(QStandardPaths::writableLocation(QStandardPaths::RuntimeLocation)+"/milin-input.log");
        return child.startDetached()?0:1;
    }
    QApplication app(argc,argv);
    QSettings conf(QSettings::IniFormat,QSettings::UserScope,"Milin","Input");
    if(app.arguments().contains("--settings"))return showSettings(conf);
    const bool warm=app.arguments().contains("--warm");
    auto bus=QDBusConnection::sessionBus();
    if(!bus.registerService("org.milin.Input")){
        if(warm)return 0;
        auto call=QDBusMessage::createMethodCall("org.milin.Input","/org/milin/Input","org.milin.Input","toggle");
        return bus.call(call).type()==QDBusMessage::ReplyMessage?0:1;
    }
    app.setQuitOnLastWindowClosed(false);
    prefs=&conf;
    initInput();
    QSocketNotifier events(wl_display_get_fd(display),QSocketNotifier::Read);
    QObject::connect(&events,&QSocketNotifier::activated,[]{if(wl_display_dispatch(display)<0)QCoreApplication::quit();});
    QTimer timer;timer.setSingleShot(true);modifierTimer=&timer;
    QObject::connect(&timer,&QTimer::timeout,[]{releaseMods();drawAll();});
    Overlay ui;overlay=&ui;leftPanel=&ui.left;rightPanel=&ui.right;
    if(!bus.registerObject("/org/milin/Input",&ui,QDBusConnection::ExportScriptableSlots))return 1;
    layoutAll();
    if(!warm)ui.toggle();
    const QString settingsDir=QFileInfo(conf.fileName()).absolutePath();
    QDir().mkpath(settingsDir);
    QFileSystemWatcher watch({settingsDir});
    QObject::connect(&watch,&QFileSystemWatcher::directoryChanged,&app,[]{layoutAll();});
    QObject::connect(app.primaryScreen(),&QScreen::geometryChanged,[]{layoutAll();});
    int rc=app.exec();
    ui.announceCircle(false);
    events.setEnabled(false);
    releaseMods();
    ui.cancelAll();
    ui.right.reportCursor(false);
    wl_display_disconnect(display);
    return rc;
}

