package my.aksara.nativeapp.feature.chat;

/** Delayed secondary motion, evaluated at the same substeps as the neck springs.
 * Local axes are aligned with the eye line. Positive whisker movement is forward.
 */
final class KittenMotion {
    private final double pace, alertRate, side;
    private double breathPhase, sniffPhase, interest, padSpeed, jawSpeed;
    private double orient, earSpeed, kick;
    private boolean following;
    double pads, jaw, breath, listen;

    KittenMotion(int i) {
        pace = 1.68 + (i * 7 % 5) * .109;
        alertRate = 3.7 + i * .63;
        side = (i % 2 == 0 ? -1 : 1);
        breathPhase = 1.7 * i;
        sniffPhase = 2.34 * i;
    }

    void advance(double dt, double time, double gaze, double turnSpeed, double stroke,
                 double rest, boolean tracking, double voice) {
        // A short orienting response on first contact. Sustained attention settles instead of pulsing.
        if (tracking && !following) kick = 1;
        following = tracking;
        kick *= Math.exp(-dt * alertRate);
        double awake = 1 - .88 * rest;
        double target = awake * Math.min(1, .55 * Math.abs(turnSpeed) + .42 * voice
                + .30 * Math.abs(gaze) + .84 * kick);
        interest += (target - interest) * (1 - Math.exp(-dt * (target > interest ? 7 : 2.4)));
        breathPhase += dt * pace * (1 - .21 * rest + .14 * interest
                + .051 * Math.sin(time * .64 + pace * 4) + .032 * Math.sin(time * .33 + side));
        breath = Math.sin(breathPhase) * .89 + .11 * Math.sin(breathPhase * 2 - .5);
        // Paired inhalations lift the nose, then the whisker pads settle with elastic follow-through.
        sniffPhase += dt * (10 + 2 * pace);
        double sniff = interest * (.55 + .45 * Math.sin(sniffPhase));
        double wantPads = 2.9 * interest + 2.6 * sniff - 1.7 * stroke + .47 * breath;
        padSpeed += (280 * (wantPads - pads) - 25 * padSpeed) * dt;
        pads += padSpeed * dt;
        double wantJaw = .65 * breath + 1.25 * rest - 1.7 * sniff + .64 * stroke;
        jawSpeed += (95 * (wantJaw - jaw) - 16 * jawSpeed) * dt;
        jaw += jawSpeed * dt;
        // Auricles lead a turn, with a smaller counter-rotation on the far side.
        double want = (.068 * gaze + .046 * side * interest) * awake * (1 - stroke);
        earSpeed += (138 * (want - orient) - 18 * earSpeed) * dt;
        orient += earSpeed * dt;
        listen = orient + .062 * side * kick;
    }
}
