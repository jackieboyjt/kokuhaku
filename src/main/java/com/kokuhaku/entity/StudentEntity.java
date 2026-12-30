package com.kokuhaku.entity;

import com.kokuhaku.game.Roster;
import com.kokuhaku.game.RunManager;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.goal.LongDoorInteractGoal;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.WanderAroundGoal;
import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;

/** One of the 40 students (and the menu girl). Skin index = student id. */
public class StudentEntity extends PathAwareEntity {
    private static final TrackedData<Integer> SKIN = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> SITTING = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> PEEK = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> FLUSTERED = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> CHATTING = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> SPEAKING = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> WAVING = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> MOOD = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.INTEGER);
    /** What they're doing with themselves at someone's door or in someone's house, and how many times they've started it. */
    private static final TrackedData<Integer> DOING = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> WET = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    /** A bandage round her left hand: a cut from somewhere, today. */
    private static final TrackedData<Boolean> BANDAGED = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    /** Which way she's lying, head to foot, once she's lain down. */
    private static final TrackedData<Float> LIE_YAW = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.FLOAT);
    /** What's wrong with the way she moves, as bits (LINGERS and the rest below). The server decides; the client draws it. */
    private static final TrackedData<Integer> PRESENCE = DataTracker.registerData(StudentEntity.class, TrackedDataHandlerRegistry.INTEGER);

    /** How they're carrying themselves. */
    public static final int AT_EASE = 0, AFRAID = 1, GRIEVING = 2;

    // Route state (server only; not saved).
    private List<Vec3d> route = List.of();
    private int routeIndex = 0;
    private String routeKey = "";
    private float arriveYaw = Float.NaN;
    private Vec3d chair = null;
    private int talkingTicks = 0;
    private ServerPlayerEntity catching = null;
    private boolean keptClose = false;
    /** Nobody will stand near you. Everybody knows what happens. */
    private static boolean shunning = false;
    private static int exempt = -1;
    private boolean staring = false;
    private int flusterTicks = 0;
    private static final double STARE_RANGE = 20;
    private static final float SHUN_DISTANCE = 4.5f;
    /** How often anyone checks they aren't in something, and how long before they do something about it. */
    private static final int CHECK_EVERY = 5, STUCK_FOR = 30, FURTHEST_ASIDE = 6;
    /** Path blocks, carpets and slabs: a body can end up a fraction inside one, and then nothing can walk it out. */
    private static final double LIFT_STEP = 0.0625, MOST_LIFT = 1.25, BODY_MARGIN = 0.02;
    private int embeddedFor = 0;
    /** How quickly anyone's head or body comes round to someone. */
    private static final float NECK_TURN = 11f, BODY_TURN = 7f;
    private static final double CHAT_GAP = 1.9, CHAT_WALK = 0.75, STARE_REACH = 5, STARED_AT = 0.97;
    private static final int SPEAK_MIN = 50, SPEAK_MORE = 90, STARE_CHECK = 10, STARE_TICKS = 50, STARE_REST = 300, LOOK_BACK = 60;
    /** How close is too close, how hard they step away, and when they see someone coming. */
    private static final double PERSONAL_SPACE = 1.05, STEP_AWAY = 0.09, SEES_COMING = 3.4, HEAD_ON = 0.75;
    private static final float PASS_ANGLE = 38f;
    private static final int SPACE_CHECK = 2, COMING_CHECK = 5;
    private float passing = 0f;
    private static final double WALKS_AWAY = 28;
    private static final int WALKS_AWAY_TICKS = 700;
    private int walkingAwayUntil = 0;
    private StudentEntity chatPartner = null;
    private int chatLeft = 0, speakFor = 0, stared = 0, waveTicks = 0, lookBack = 0;
    private PlayerEntity listeningTo = null, lookingBackAt = null;
    /** Stood in line: now and then a look aside, a few degrees, held a moment, and back to the front. */
    private static final int GLANCE_ODDS = 600, GLANCE_MIN = 30, GLANCE_MORE = 30, GLANCE_BACK = 10;
    private static final float GLANCE_TURN = 3f;
    private int glanceFor = 0;
    private float glanceBy = 0f;
    private boolean walkTalking = false;

    public StudentEntity(EntityType<? extends PathAwareEntity> type, World world) {
        super(type, world);
        setPersistent();
        if (getNavigation() instanceof MobNavigation nav) {
            nav.setCanPathThroughDoors(true);
            nav.setCanEnterOpenDoors(true);
        }
        // Mobs refuse to step onto rails by default, and the walk to school crosses the railway.
        setPathfindingPenalty(net.minecraft.entity.ai.pathing.PathNodeType.UNPASSABLE_RAIL, 0f);
        // Up a kerb the way anyone goes up a kerb: in their stride, not with a hop.
        setStepHeight(1f);
        moveControl = new HumanMoveControl(this);
    }

    @Override
    protected net.minecraft.entity.ai.pathing.EntityNavigation createNavigation(World world) {
        return new RoadsideNavigation(this, world);
    }

    /** Her head stays turned to you, wherever she's going. If you're watching for it, it's the one thing that gives her away. */
    public void setStaring(boolean stare) {
        staring = stare;
    }

    public boolean isStaring() {
        return staring;
    }

    /** Where they've gone once the day's over, as opposed to anywhere else. */
    public boolean isHeadingToHomeOrClub() {
        return routeKey.startsWith("home") || routeKey.startsWith("club");
    }

    /** Everyone but her steps out of your way. */
    public static void setShunning(boolean on, int she) {
        shunning = on;
        exempt = she;
    }

    private boolean held = false;

    /** Stopped on the spot for now, route and all. */
    public void setHeld(boolean stop) {
        held = stop;
    }

    public boolean isHeld() {
        return held;
    }

    /** She goes where you go, so she doesn't wander off by herself. */
    public void setKeptClose(boolean close) {
        keptClose = close;
    }

    public boolean isKeptClose() {
        return keptClose;
    }

    public boolean isChatting() {
        return dataTracker.get(CHATTING);
    }

    public boolean isSpeaking() {
        return dataTracker.get(SPEAKING);
    }


    public boolean isWaving() {
        return dataTracker.get(WAVING);
    }

    public int getMood() {
        return dataTracker.get(MOOD);
    }

    public void setMood(int mood) {
        dataTracker.set(MOOD, mood);
    }


    /**
     * Something a visitor does, out on your step or in your house: knocking, looking at the time,
     * getting impatient, hugging herself in the rain, sat talking on the sofa, lying in bed.
     */
    public static final int NOTHING = 0, KNOCKING = 1, KNOCKING_HARD = 2, KNOCKING_SOFT = 3, WATCH = 4, IMPATIENT = 5, HUGGING = 6, SOFA = 7, LYING = 8;

    /**
     * Stopped dead to look at you, and how: perfectly still, her head going over to one side, arms wrapped
     * round herself, fingers going against her arm, or still but for a jerk of the head now and then. Any
     * girl can do it, her or not, so it's never anything to go on. See Fixation.
     */
    public static final int STILL = 9, TILTED = 10, HELD_SELF = 11, DRUMMING = 12, TWITCHING = 13;
    /** A shape a long way behind you in the rain, under a black umbrella. */
    public static final int UNDER_UMBRELLA = 14;
    /** Bowing from the waist: to the front of the class, first thing and last. */
    public static final int BOWING = 15;
    /** The last of everything above, for anything that keeps one of something per kind. */
    public static final int LAST_DOING = BOWING;
    /**
     * On the class ski trip: on their skis going down, over in the snow, or sat on the chairlift. Drawn their own
     * way (SkiPoses), so they're kept out of the visitor's things above.
     */
    public static final int SKIING = 40, SKI_FALLEN = 41, ON_THE_CHAIR = 42;

    public static boolean onSkis(int what) {
        return what >= SKIING && what <= ON_THE_CHAIR;
    }

    public static boolean isFixed(int what) {
        return what >= STILL && what <= TWITCHING;
    }

    /**
     * A knock, by kind (KNOCKING, KNOCKING_HARD, KNOCKING_SOFT): how many raps, how far apart (ms), the
     * hand coming up first and staying a moment after. The server waits it out; the hand on the client
     * makes the sound, so you hear each one as her knuckles meet the door.
     */
    public static final int[] KNOCKS = {0, 3, 5, 2}, KNOCK_GAP_MS = {0, 300, 190, 560};
    public static final int KNOCK_RAISE_MS = 420, KNOCK_AFTER_MS = 380;

    public static boolean isKnock(int what) {
        return what >= KNOCKING && what <= KNOCKING_SOFT;
    }

    /** How long a knock of this kind takes, raising the hand to dropping it, in ticks. */
    public static int knockTicks(int kind) {
        return (KNOCK_RAISE_MS + KNOCKS[kind] * KNOCK_GAP_MS[kind] + KNOCK_AFTER_MS) / 50 + 1;
    }

    public int doing() {
        return dataTracker.get(DOING) & 0xFF;
    }

    /** Goes up by one each time they start something, so knocking twice in a row is two knocks and not one long one. */
    public int doingCount() {
        return dataTracker.get(DOING) >>> 8;
    }

    public void setDoing(int what) {
        int now = dataTracker.get(DOING);
        dataTracker.set(DOING, what | ((now >>> 8) + 1) << 8);
    }

    /** Caught in the rain, and still dripping. */
    public boolean isWet() {
        return dataTracker.get(WET);
    }

    public void setWet(boolean wet) {
        dataTracker.set(WET, wet);
    }

    public boolean isBandaged() {
        return dataTracker.get(BANDAGED);
    }

    public void setBandaged(boolean bandaged) {
        dataTracker.set(BANDAGED, bandaged);
    }

    public float lieYaw() {
        return dataTracker.get(LIE_YAW);
    }

    /** Lies down in a bed (or on a futon) with her feet the way this faces. */
    public void lieDown(float yaw) {
        dataTracker.set(LIE_YAW, yaw);
        setDoing(LYING);
    }

    public void wave(int ticks) {
        waveTicks = ticks;
        dataTracker.set(WAVING, true);
    }

    /** Talking on the walk to school, with their hands. */
    public void setWalkTalking(boolean talking) {
        walkTalking = talking;
        if (chatPartner == null) dataTracker.set(SPEAKING, talking);
    }

    /** On their way to a seat at lunch, which they walk right up to: there are no desks to squeeze between. */
    public boolean goingToLunch() {
        return routeKey.startsWith("lunch@");
    }

    /** Everyone has their own walk, and from the third week nobody dawdles. */
    public double pace() {
        int skin = getSkin();
        double own = 0.95 + (skin * 37 % 11) * 0.01;
        if (skin < Roster.TOTAL) {
            own *= switch (Roster.get(skin).personality()) {
                case SPORTY -> 1.1;
                case CHEERFUL -> 1.04;
                case SHY -> 0.93;
                case POLITE -> 0.96;
                default -> 1.0;
            };
        }
        // Out in the country nobody hurries.
        if (com.kokuhaku.game.Countryside.isFolk(skin)) own *= 0.8;
        return getMood() == AFRAID ? own * 1.06 : getMood() == GRIEVING ? own * 0.9 : own;
    }

    public void startChat(StudentEntity with, int ticks) {
        // Turned round to stand facing someone and not moving: she isn't about to chat, and her head can't be in two places.
        if (isFacing() || with.isFacing()) return;
        chatPartner = with;
        with.chatPartner = this;
        chatLeft = with.chatLeft = ticks;
        speakFor = SPEAK_MIN;
        with.speakFor = 0;
        dataTracker.set(SPEAKING, true);
        with.dataTracker.set(SPEAKING, false);
        dataTracker.set(CHATTING, true);
        with.dataTracker.set(CHATTING, true);
    }

    private void endChat() {
        StudentEntity other = chatPartner;
        chatPartner = null;
        dataTracker.set(SPEAKING, false);
        if (other != null && other.chatPartner == this) other.endChat();
    }

    /** Turns to them a little at a time: head first, the rest of them after. */
    private void turnTowards(net.minecraft.entity.Entity who) {
        getLookControl().lookAt(who, NECK_TURN, NECK_TURN);
        float wanted = (float) (Math.toDegrees(Math.atan2(who.getZ() - getZ(), who.getX() - getX())) - 90);
        float next = getYaw() + net.minecraft.util.math.MathHelper.clamp(net.minecraft.util.math.MathHelper.wrapDegrees(wanted - getYaw()), -BODY_TURN, BODY_TURN);
        setYaw(next);
        setBodyYaw(next);
    }

    private void tickChat() {
        StudentEntity other = chatPartner;
        if (--chatLeft <= 0 || other.isRemoved() || hasRoute() || other.hasRoute() || talkingTicks > 0 || isAiDisabled() || squaredDistanceTo(other) > 100) {
            endChat();
            return;
        }
        if (squaredDistanceTo(other) > CHAT_GAP * CHAT_GAP) {
            if (age % 10 == 0) getNavigation().startMovingTo(other, CHAT_WALK);
            return;
        }
        getNavigation().stop();
        turnTowards(other);
        // They take it in turns, more or less.
        if (--speakFor <= 0) {
            boolean me = !isSpeaking();
            dataTracker.set(SPEAKING, me);
            other.dataTracker.set(SPEAKING, !me);
            speakFor = other.speakFor = SPEAK_MIN + getRandom().nextInt(SPEAK_MORE);
        }
    }

    /** Stare at someone long enough and they notice. What they do about it depends who they are. */
    private void watchForStares() {
        PlayerEntity near = getWorld().getClosestPlayer(this, STARE_REACH);
        if (near == null || isTalking() || isSittingDown() || !isGirlOrBoy()) {
            stared = Math.min(stared, 0);
            return;
        }
        Vec3d to = getEyePos().subtract(near.getEyePos()).normalize();
        boolean atMe = near.getRotationVec(1f).dotProduct(to) > STARED_AT && canSee(near);
        stared = atMe ? stared + STARE_CHECK : Math.min(stared, 0);
        if (stared < STARE_TICKS) {
            if (stared < 0) stared += STARE_CHECK;
            return;
        }
        stared = -STARE_REST;
        switch (Roster.get(getSkin()).personality()) {
            case SHY -> fluster(LOOK_BACK);
            case CHEERFUL -> wave(LOOK_BACK / 2);
            default -> {
                lookBack = LOOK_BACK;
                lookingBackAt = near;
            }
        }
    }

    private boolean isGirlOrBoy() {
        return getSkin() < Roster.TOTAL;
    }

    private boolean inTheirSpace(net.minecraft.entity.Entity other) {
        if (other == this || other.hasVehicle() || other == chatPartner) return false;
        if (other instanceof StudentEntity s) return !s.isSittingDown();
        return other instanceof PlayerEntity p && !p.isSpectator();
    }

    /** Nobody stands in anyone. Two people who end up too close drift apart, the way people do. */
    private void keepTheirDistance() {
        if (noClip || isAiDisabled() || hasVehicle() || isSittingDown() || getPeek() != 0 || talkingTicks > 0) return;
        double awayX = 0, awayZ = 0;
        for (var other : getWorld().getOtherEntities(this, getBoundingBox().expand(PERSONAL_SPACE, 0.5, PERSONAL_SPACE), this::inTheirSpace)) {
            double dx = getX() - other.getX(), dz = getZ() - other.getZ(), gap = Math.sqrt(dx * dx + dz * dz);
            if (gap >= PERSONAL_SPACE) continue;
            if (gap < 0.01) {
                // Exactly on top of each other: pick a way, and not the same way.
                dx = Math.sin(getId());
                dz = Math.cos(getId());
                gap = 1;
            }
            double push = (PERSONAL_SPACE - gap) / PERSONAL_SPACE;
            awayX += dx / gap * push;
            awayZ += dz / gap * push;
        }
        if (awayX == 0 && awayZ == 0) return;
        double nextX = getX() + awayX, nextZ = getZ() + awayZ;
        if (com.kokuhaku.world.town.Town.isRoad(getWorld(), (int) Math.floor(nextX), (int) Math.floor(nextZ))) return;
        addVelocity(awayX * STEP_AWAY, 0, awayZ * STEP_AWAY);
    }

    /** Someone walking straight at them: they drift to the left, like everyone does here. */
    private void watchWhereTheyreGoing() {
        passing = 0f;
        if (noClip || isAiDisabled() || !getNavigation().isFollowingPath()) return;
        Vec3d facing = Vec3d.fromPolar(0f, getYaw());
        for (var other : getWorld().getOtherEntities(this, getBoundingBox().expand(SEES_COMING, 0.5, SEES_COMING), this::inTheirSpace)) {
            Vec3d to = other.getPos().subtract(getPos()).multiply(1, 0, 1);
            if (to.length() < SEES_COMING && to.normalize().dotProduct(facing) > HEAD_ON) {
                passing = PASS_ANGLE;
                return;
            }
        }
    }

    /** Degrees off their path, for getting past someone. */
    public float passing() {
        return passing;
    }

    private void tickCompany() {
        if (listeningTo != null) {
            if (talkingTicks <= 0 || listeningTo.isRemoved()) listeningTo = null;
            else turnTowards(listeningTo);
        }
        if (chatPartner != null) tickChat();
        if (lookBack > 0 && --lookBack > 0 && lookingBackAt != null) getLookControl().lookAt(lookingBackAt, NECK_TURN, NECK_TURN);
        if (waveTicks > 0 && --waveTicks == 0) dataTracker.set(WAVING, false);

        boolean talking = listeningTo != null || walkTalking;
        dataTracker.set(CHATTING, talking || chatPartner != null);
        if (chatPartner == null) dataTracker.set(SPEAKING, talking);
        if (age % STARE_CHECK == 0) watchForStares();
        if (age % SPACE_CHECK == 0) keepTheirDistance();
        if (age % COMING_CHECK == 0) watchWhereTheyreGoing();
    }

    public static DefaultAttributeContainer.Builder createStudentAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 20.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.25)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 48.0);
    }

    @Override
    protected void initDataTracker() {
        super.initDataTracker();
        dataTracker.startTracking(SKIN, 0);
        dataTracker.startTracking(SITTING, false);
        dataTracker.startTracking(PEEK, 0);
        dataTracker.startTracking(FLUSTERED, false);
        dataTracker.startTracking(CHATTING, false);
        dataTracker.startTracking(SPEAKING, false);

        dataTracker.startTracking(WAVING, false);
        dataTracker.startTracking(MOOD, AT_EASE);
        dataTracker.startTracking(DOING, NOTHING);
        dataTracker.startTracking(WET, false);
        dataTracker.startTracking(BANDAGED, false);
        dataTracker.startTracking(LIE_YAW, 0f);
        dataTracker.startTracking(PRESENCE, 0);
    }

    // ------------------------------------------------------------ presence

    /**
     * Something not right in how she moves, getting worse as the month goes on. Each is a bit of presence(); the server
     * sets them (see game.Presence) and the client draws them (Mannerisms, StudentRenderer). Any of them can be set on
     * anyone, so a scene can call them up on whoever it likes.
     * LINGERS: a look at you, held a beat longer than anyone holds one, and dropped too quickly.
     * BENDS: her head goes over further than a neck goes, while she looks.
     * STILLS: now and then she goes perfectly still, mid-movement, not even breathing, while everyone round her moves.
     * EYES: in the dark, the faintest light in her eyes. Drawn only where it's dark enough to see it.
     * FACING: she's turned to face someone while their back was turned, and holds it, still (see faceWhenUnseen).
     */
    public static final int LINGERS = 1, BENDS = 2, STILLS = 4, EYES = 8, FACING = 16;

    public int presence() {
        return dataTracker.get(PRESENCE);
    }

    public boolean hasPresence(int flag) {
        return (presence() & flag) != 0;
    }

    /** Sets everything but FACING, which is this entity's own business (faceWhenUnseen). */
    public void setPresence(int flags) {
        dataTracker.set(PRESENCE, flags & ~FACING | presence() & FACING);
    }

    private PlayerEntity facingFor = null;
    private int facingLeft = 0, facingSeen = 0;
    /** How long she holds it once they've seen her, and how much of them has to be turned to her for that. */
    private static final int FACING_SEEN_FOR = 50;
    private static final double SEES_HER = 0.55;

    /**
     * Turned to face this player, whatever she was doing, for up to this many ticks: she holds it, still, and once
     * they've turned round and had a good look, a moment more, and then she carries on. Server only. Only while she's
     * standing about: anything that sets her walking or sits her down ends it.
     */
    public void faceWhenUnseen(PlayerEntity p, int ticks) {
        if (getWorld().isClient || p == null) return;
        facingFor = p;
        facingLeft = ticks;
        facingSeen = 0;
        getNavigation().stop();
        dataTracker.set(PRESENCE, presence() | FACING);
    }

    public void stopFacing() {
        facingFor = null;
        facingLeft = 0;
        if (hasPresence(FACING)) dataTracker.set(PRESENCE, presence() & ~FACING);
    }

    public boolean isFacing() {
        return facingFor != null;
    }

    /** Whether this player has her in front of them and in sight. */
    public boolean seenBy(PlayerEntity p) {
        Vec3d to = getEyePos().subtract(p.getEyePos()).normalize();
        return p.getRotationVec(1f).dotProduct(to) > SEES_HER && p.canSee(this);
    }

    private void tickFacing() {
        if (facingFor == null) return;
        PlayerEntity p = facingFor;
        if (--facingLeft <= 0 || p.isRemoved() || p.getWorld() != getWorld() || hasRoute() && !held || getNavigation().isFollowingPath() || isSittingDown() || hasVehicle() || getPeek() != 0 || isTalking()
                || squaredDistanceTo(p) > 32 * 32) {
            stopFacing();
            return;
        }
        if (seenBy(p) && ++facingSeen >= FACING_SEEN_FOR) {
            stopFacing();
            return;
        }
        float yaw = (float) (Math.toDegrees(Math.atan2(p.getZ() - getZ(), p.getX() - getX())) - 90);
        setYaw(yaw);
        setBodyYaw(yaw);
        setHeadYaw(yaw);
        getLookControl().lookAt(p, 90f, 90f);
    }

    /** Head down, looking anywhere but at you, for a moment. */
    public void fluster(int ticks) {
        flusterTicks = ticks;
        dataTracker.set(FLUSTERED, true);
    }

    public boolean isFlustered() {
        return dataTracker.get(FLUSTERED);
    }

    /** At their desk, in their chair. */
    public boolean isSittingDown() {
        return dataTracker.get(SITTING);
    }

    /** Running off, after peeking. */
    public static final int RUNNING = 2;
    /** Just a black shape, standing there. */
    public static final int SILHOUETTE = 3;
    /** You, on the floor; her, with your ankle; you, in the chair. */
    public static final int DRAGGED = 4, HAULING = 5, TIED = 6;

    /** Leaning out from a corner: 1 or -1 for the side, 0 if not. */
    public int getPeek() {
        return dataTracker.get(PEEK);
    }

    public void setPeek(int side) {
        dataTracker.set(PEEK, side);
    }

    public int getSkin() {
        return dataTracker.get(SKIN);
    }

    public void setSkin(int skin) {
        dataTracker.set(SKIN, skin);
    }

    public boolean isGirl() {
        return getSkin() < Roster.GIRLS;
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putInt("Skin", getSkin());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        setSkin(nbt.getInt("Skin"));
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void initGoals() {
        goalSelector.add(0, new LongDoorInteractGoal(this, true));
        goalSelector.add(1, new net.minecraft.entity.ai.goal.FleeEntityGoal<>(this, PlayerEntity.class, SHUN_DISTANCE, 1.1, 1.25) {
            @Override
            public boolean canStart() {
                return shunning && getSkin() != exempt && !isSittingDown() && !isAiDisabled() && !hasVehicle() && super.canStart();
            }
        });
        goalSelector.add(2, new RouteGoal(this));
        // Each other, not you: nobody follows you round the room with their head like a villager.
        goalSelector.add(4, new LookAtEntityGoal(this, StudentEntity.class, 5f, 0.4f) {
            @Override
            public boolean canStart() {
                return !isChatting() && !inLine() && !isFacing() && super.canStart();
            }

            @Override
            public boolean shouldContinue() {
                return !isChatting() && !inLine() && !isFacing() && super.shouldContinue();
            }
        });
        goalSelector.add(5, new WanderAroundGoal(this, 0.5, 300) {
            @Override
            public boolean canStart() {
                // Indoors only: outside, nobody just wanders off the pavement.
                return !hasRoute() && !isSittingDown() && !isCatchingUp() && !keptClose && !isChatting() && !inLine() && !isFacing() && !getWorld().isSkyVisible(getBlockPos()) && super.canStart();
            }
        });
        goalSelector.add(6, new LookAroundGoal(this) {
            @Override
            public boolean canStart() {
                return !isChatting() && !inLine() && !isFacing() && super.canStart();
            }

            @Override
            public boolean shouldContinue() {
                return !isChatting() && !inLine() && !isFacing() && super.shouldContinue();
            }
        });
    }

    // ---------------------------------------------------------------- route

    /** Developer testing only: where they think they are going. */
    public String routeKey() {
        return routeKey;
    }

    /** Arrived at their place in the lines at assembly, and stood there. */
    public boolean inLine() {
        String key = routeKey();
        return !hasRoute() && key != null && key.startsWith("assembly:");
    }

    /**
     * In line, facing the front: square on to it, and the head with it, unless it's turned to something that
     * matters (you staring at them, or her staring at you). Once in a long while a small look aside, and back.
     */
    public void faceFront(float yaw) {
        setYaw(yaw);
        setBodyYaw(yaw);
        if (staring || lookBack > 0 || glanceFor > 0) return;
        if (Math.abs(net.minecraft.util.math.MathHelper.wrapDegrees(getHeadYaw() - yaw)) < 12f) setHeadYaw(yaw);
        if (getRandom().nextInt(GLANCE_ODDS) == 0) {
            glanceFor = GLANCE_MIN + getRandom().nextInt(GLANCE_MORE);
            glanceBy = (getRandom().nextBoolean() ? 1 : -1) * (10f + getRandom().nextFloat() * 14f);
        }
    }

    /** A look aside from the line: slowly round, a moment, and slowly back. */
    private void glance() {
        if (glanceFor <= 0) return;
        glanceFor--;
        if (!inLine() || staring || lookBack > 0) {
            glanceFor = 0;
            return;
        }
        // The last half second of it is the head coming back round, as slowly as it went.
        Vec3d to = Vec3d.fromPolar(0f, getBodyYaw() + (glanceFor > GLANCE_BACK ? glanceBy : 0f)).multiply(6);
        getLookControl().lookAt(getX() + to.x, getEyeY(), getZ() + to.z, GLANCE_TURN, 10f);
    }

    public boolean isHeadingTo(String key) {
        return key.equals(routeKey);
    }

    /** Replaces the route. A chair (or NaN yaw for none) is where they settle on arrival. */
    public void setRoute(String key, List<Vec3d> points, Vec3d chairAt, float yawOnArrival) {
        routeKey = key;
        route = points;
        routeIndex = 0;
        laidUntil = 0;
        chair = chairAt;
        arriveYaw = yawOnArrival;
        if (isSittingDown()) offTheSeat();
        dataTracker.set(SITTING, false);
        if (!getWorld().isClient) com.kokuhaku.game.Paths.ask(this);
    }

    /** How far along the route it's been laid out on the ground. Past that it's only waypoints. */
    private int laidUntil = 0;

    public List<Vec3d> routeLeft() {
        return List.copyOf(route.subList(Math.min(routeIndex, route.size()), route.size()));
    }

    public void laidOut(List<Vec3d> points, int laid) {
        route = points;
        routeIndex = 0;
        laidUntil = laid;
    }

    public boolean onLaidRoute() {
        return routeIndex < laidUntil;
    }

    /** Sits straight down on a chair that's right there. */
    public void sitOn(BlockPos seat, float yaw) {
        getNavigation().stop();
        refreshPositionAndAngles(seat.getX() + 0.5, seat.getY() + 0.5, seat.getZ() + 0.5, yaw, 0f);
        setBodyYaw(yaw);
        setHeadYaw(yaw);
        dataTracker.set(SITTING, true);
    }

    /** Sat down right where they are. */
    public void sit() {
        dataTracker.set(SITTING, true);
    }

    public void standUp() {
        if (isSittingDown()) offTheSeat();
        dataTracker.set(SITTING, false);
    }

    /**
     * Up out of a chair onto the floor beside it, behind it if there's room, the way anyone gets up from a desk.
     * Standing up where they sat left them stood on the seat, between the desks, where no way out could be found
     * from: they stood there stuck until nobody was looking.
     */
    private void offTheSeat() {
        if (getWorld().isClient) return;
        BlockPos seat = BlockPos.ofFloored(getX(), getY() + 0.01, getZ());
        net.minecraft.block.BlockState state = getWorld().getBlockState(seat);
        if (state.getCollisionShape(getWorld(), seat).isEmpty() || !com.kokuhaku.world.town.Furniture.is(getWorld(), seat, state)) return;
        float yaw = getYaw() * net.minecraft.util.math.MathHelper.RADIANS_PER_DEGREE;
        double fx = -net.minecraft.util.math.MathHelper.sin(yaw), fz = net.minecraft.util.math.MathHelper.cos(yaw);
        // Behind first, then either side, then in front; then the corners.
        double[][] ways = {{-fx, -fz}, {fz, -fx}, {-fz, fx}, {fx, fz}, {-fx + fz, -fz - fx}, {-fx - fz, -fz + fx}};
        for (double[] w : ways) {
            BlockPos to = seat.add((int) Math.round(w[0]), 0, (int) Math.round(w[1]));
            if (!standable(to)) continue;
            refreshPositionAndAngles(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, getYaw(), 0f);
            return;
        }
    }

    private boolean standable(BlockPos feet) {
        World world = getWorld();
        return world.getBlockState(feet).getCollisionShape(world, feet).isEmpty() && world.getBlockState(feet.up()).getCollisionShape(world, feet.up()).isEmpty()
                && world.getBlockState(feet.down()).isSideSolidFullSquare(world, feet.down(), net.minecraft.util.math.Direction.UP);
    }

    /** Nobody wants to be near this. They get up and go, and don't look back. */
    public void walkAwayFrom(Vec3d spot) {
        if (noClip || isAiDisabled() || hasVehicle()) return;
        Vec3d way = getPos().subtract(spot).multiply(1, 0, 1);
        if (way.lengthSquared() < 0.01) way = new Vec3d(Math.sin(getId()), 0, Math.cos(getId()));
        Vec3d far = getPos().add(way.normalize().multiply(WALKS_AWAY));
        talkingTicks = 0;
        listeningTo = null;
        if (chatPartner != null) endChat();
        chair = null;
        walkingAwayUntil = age + WALKS_AWAY_TICKS;
        setRoute("leaving", List.of(far), null, Float.NaN);
    }

    public boolean isWalkingAway() {
        return age < walkingAwayUntil;
    }

    /** Up and out of the chair, to the aisle. */
    public void sentAway(Vec3d aisle) {
        chair = null;
        setRoute("moved", List.of(aisle), null, Float.NaN);
    }

    /** Puts them straight at their destination (used overnight). */
    public void placeAt(String key, Vec3d pos) {
        routeKey = key;
        route = List.of();
        routeIndex = 0;
        catching = null;
        dataTracker.set(SITTING, false);
        getNavigation().stop();
        refreshPositionAndAngles(pos.x, pos.y, pos.z, getYaw(), 0f);
    }

    /** Where they were going is no good from here. The next timetable check works out a fresh way. */
    public void replan() {
        routeKey = "";
        route = List.of();
        routeIndex = 0;
        laidUntil = 0;
    }

    private static Vec3d keepOut = null;

    /** Everybody finds a reason to stay away from here, for now. */
    public static void setKeepOut(Vec3d at) {
        keepOut = at;
    }

    public static Vec3d keepOut() {
        return keepOut;
    }

    /** Heading for a chair, which is reached by squeezing between desks. */
    public boolean headedForChair() {
        return chair != null;
    }

    public boolean hasRoute() {
        return routeIndex < route.size();
    }

    public boolean onLastWaypoint() {
        return routeIndex == route.size() - 1;
    }

    public int waypointsLeft() {
        return Math.max(0, route.size() - routeIndex);
    }

    public Vec3d waypoint() {
        return hasRoute() ? route.get(routeIndex) : null;
    }

    /** The one they've just come from, if any. */
    public Vec3d waypointBefore() {
        return routeIndex > 0 && routeIndex <= route.size() ? route.get(routeIndex - 1) : null;
    }

    /** How far there is still to walk, along the way and not as the crow flies. */
    public double distanceLeft() {
        if (!hasRoute()) return 0;
        double left = getPos().distanceTo(route.get(routeIndex));
        for (int i = routeIndex + 1; i < route.size(); i++) left += route.get(i - 1).distanceTo(route.get(i));
        return left;
    }

    public Vec3d waypointAhead(int steps) {
        return route.get(Math.min(route.size() - 1, routeIndex + steps));
    }

    public void advanceRoute() {
        routeIndex++;
        if (!hasRoute()) {
            getNavigation().stop();
            if (chair != null) {
                refreshPositionAndAngles(chair.x, chair.y + 0.5, chair.z, arriveYaw, 0f);
                setBodyYaw(arriveYaw);
                setHeadYaw(arriveYaw);
                dataTracker.set(SITTING, true);
                // The legs of it, on the floor.
                getWorld().playSound(null, getBlockPos(), net.minecraft.sound.SoundEvents.BLOCK_WOOD_HIT, net.minecraft.sound.SoundCategory.NEUTRAL, 0.25f, 0.7f);
            }
        }
    }

    // ------------------------------------------------------------- friends

    /** Run over to the player ("Wait up!"), then say something. */
    public void catchUpWith(ServerPlayerEntity player) {
        catching = player;
    }

    public boolean isCatchingUp() {
        return catching != null;
    }

    public void tickCatchUp(double speed) {
        if (catching.isRemoved() || squaredDistanceTo(catching) > 60 * 60) {
            catching = null;
        } else if (squaredDistanceTo(catching) < 3.5 * 3.5) {
            getNavigation().stop();
            talkingTicks = 20 * 10;
            RunManager.friendArrived(catching, this);
            catching = null;
        } else {
            getNavigation().startMovingTo(catching, speed);
        }
    }

    public boolean isTalking() {
        return talkingTicks > 0;
    }

    /** Sitting is sitting: nothing moves them, and nothing turns them. */
    private Vec3d seatedAt = null;
    private float seatedYaw = 0f;

    @Override
    protected float turnHead(float bodyRotation, float headRotation) {
        if (!isSittingDown()) return super.turnHead(bodyRotation, headRotation);
        setBodyYaw(getYaw());
        return headRotation;
    }

    @Override
    public void travel(Vec3d movement) {
        if (isSittingDown()) {
            setVelocity(Vec3d.ZERO);
            return;
        }
        super.travel(movement);
    }

    @Override
    public void pushAwayFrom(net.minecraft.entity.Entity entity) {
        if (!isSittingDown()) super.pushAwayFrom(entity);
    }

    /** Shifted over while sat down (along a sofa, back onto a pillow): the chair she stays in is here now. */
    public void shiftSeat(Vec3d at, float yaw) {
        refreshPositionAndAngles(at.x, at.y, at.z, yaw, getPitch());
        setBodyYaw(yaw);
        if (isSittingDown()) {
            seatedAt = at;
            seatedYaw = yaw;
        }
    }

    private void stayInTheChair() {
        if (!isSittingDown()) {
            seatedAt = null;
            return;
        }
        if (seatedAt == null) {
            seatedAt = getPos();
            seatedYaw = getYaw();
        }
        setVelocity(Vec3d.ZERO);
        if (!getPos().equals(seatedAt)) setPosition(seatedAt);
        setBodyYaw(seatedYaw);
        setYaw(seatedYaw);
    }

    /** As high a step as anyone takes with a chair or a desk at their shin: not up onto the seat, let alone the desk. */
    private static final float BY_THE_FURNITURE = 0.4f;

    /**
     * Up a kerb in their stride, but never up onto the furniture. A whole block's step took anyone who brushed a
     * classroom chair up onto it, and from there onto the desk, where they stood stuck above the room.
     */
    @Override
    public float getStepHeight() {
        float step = super.getStepHeight();
        if (step <= BY_THE_FURNITURE || getWorld().isClient || hasVehicle() || noClip) return step;
        net.minecraft.util.math.Box reach = getBoundingBox().expand(0.3, 0, 0.3);
        int y = net.minecraft.util.math.MathHelper.floor(getY() + 0.01);
        BlockPos.Mutable at = new BlockPos.Mutable();
        for (int x = net.minecraft.util.math.MathHelper.floor(reach.minX); x <= net.minecraft.util.math.MathHelper.floor(reach.maxX); x++) {
            for (int z = net.minecraft.util.math.MathHelper.floor(reach.minZ); z <= net.minecraft.util.math.MathHelper.floor(reach.maxZ); z++) {
                at.set(x, y, z);
                net.minecraft.block.BlockState state = getWorld().getBlockState(at);
                if (state.isAir()) continue;
                // Chairs, and anything a whole block high that's furniture: a doorstep or a flight of stairs is never either.
                boolean seat = state.isOf(net.minecraft.block.Blocks.PURPUR_STAIRS) || state.getBlock() instanceof net.minecraft.block.AnvilBlock;
                if ((seat || state.isFullCube(getWorld(), at)) && com.kokuhaku.world.town.Furniture.is(getWorld(), at, state)) return BY_THE_FURNITURE;
            }
        }
        return step;
    }

    @Override
    public void tick() {
        super.tick();
        if (!getWorld().isClient) stayInTheChair();
        if (talkingTicks > 0) talkingTicks--;
        if (flusterTicks > 0 && --flusterTicks == 0) dataTracker.set(FLUSTERED, false);
        if (!getWorld().isClient) tickCompany();
        if (!getWorld().isClient) glance();
        // In line the body holds square to the front, wherever the head goes.
        if (!getWorld().isClient && inLine() && !hasVehicle()) setBodyYaw(getYaw());
        if (!getWorld().isClient && age % CHECK_EVERY == 0) checkFree();
        if (!getWorld().isClient) tickFacing();
        if (staring && !getWorld().isClient) {
            PlayerEntity near = getWorld().getClosestPlayer(this, STARE_RANGE);
            if (near != null) getLookControl().lookAt(near, NECK_TURN, NECK_TURN);
        }
    }

    /** Whether a block is where their body is. */
    private boolean embedded(double up) {
        return !getWorld().isSpaceEmpty(this, getBoundingBox().contract(BODY_MARGIN).offset(0, up, 0));
    }

    private void checkFree() {
        if (noClip || hasVehicle() || isSittingDown() || isAiDisabled()) {
            embeddedFor = 0;
            return;
        }
        embeddedFor = embedded(0) ? embeddedFor + CHECK_EVERY : 0;
        if (embeddedFor >= STUCK_FOR) settle();
        // However they got up there, nobody stays stood on a table.
        if (isOnGround() && com.kokuhaku.world.town.Furniture.at(getWorld(), getBlockPos().down())) stepAside(getPos());
    }

    /** Up out of whatever they've ended up in, or to the nearest clear ground if that won't do it. */
    public void settle() {
        embeddedFor = 0;
        if (!embedded(0)) return;
        for (double up = LIFT_STEP; up <= MOST_LIFT; up += LIFT_STEP) {
            if (embedded(up)) continue;
            getNavigation().stop();
            setPosition(getX(), getY() + up, getZ());
            replan();
            return;
        }
        stepAside(getPos());
    }

    /** They can't get anywhere from here: onto the nearest clear ground, on the side they were going. */
    public void stepAside(Vec3d towards) {
        if (!(getWorld() instanceof net.minecraft.server.world.ServerWorld world)) return;
        BlockPos at = getBlockPos(), best = null;
        double closest = Double.MAX_VALUE;
        for (int ring = 1; ring <= FURTHEST_ASIDE && best == null; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    for (int dy = -1; dy <= 3; dy++) {
                        BlockPos spot = at.add(dx, dy, dz);
                        if (!RunManager.standable(world, spot) || com.kokuhaku.world.town.Town.isRoad(world, spot.getX(), spot.getZ()) || !asideTo(world, at, spot)) continue;
                        double gap = spot.getSquaredDistance(towards);
                        if (gap < closest) {
                            closest = gap;
                            best = spot;
                        }
                    }
                }
            }
        }
        if (best == null) return;
        getNavigation().stop();
        refreshPositionAndAngles(best.getX() + 0.5, best.getY(), best.getZ() + 0.5, getYaw(), 0f);
        replan();
    }

    /** The street, and the railway's bed sunk below it between these. */
    private static final int STREET_Y = 22, BED_WEST = -723, BED_EAST = -705;

    /**
     * Somewhere a person would really step to: not down off the street into the railway's bed or a drain, and not up
     * onto a fence, a wall, a railing or a hedge. Those passed for clear ground, and a student stuck by a crossing post
     * was put in the bed and walked along it, or up on top of a fence.
     */
    private static boolean asideTo(net.minecraft.server.world.ServerWorld world, BlockPos from, BlockPos spot) {
        if (spot.getY() < from.getY() && spot.getY() < STREET_Y) return false;
        boolean inTheBed = from.getY() < STREET_Y && from.getX() >= BED_WEST && from.getX() <= BED_EAST;
        if (!inTheBed && spot.getY() < STREET_Y && spot.getX() >= BED_WEST && spot.getX() <= BED_EAST) return false;
        net.minecraft.block.Block under = world.getBlockState(spot.down()).getBlock();
        return !(under instanceof net.minecraft.block.FenceBlock || under instanceof net.minecraft.block.WallBlock
                || under instanceof net.minecraft.block.PaneBlock || under instanceof net.minecraft.block.LeavesBlock
                || under instanceof net.minecraft.block.FenceGateBlock);
    }

    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (hand != Hand.MAIN_HAND) {
            return ActionResult.PASS;
        }
        // A figure in a corner or down the street is not someone you can talk to.
        if (getPeek() != 0) {
            return ActionResult.PASS;
        }
        if (player instanceof ServerPlayerEntity sp && RunManager.isRun(sp.server)) {
            talkingTicks = 20 * 15;
            listeningTo = sp;
            getNavigation().stop();
            RunManager.talk(sp, this);
        }
        return ActionResult.success(getWorld().isClient);
    }
}
