#include <Halide.h>
#include <string>
using namespace Halide;
int main(int argc,char** argv) {
    if(argc!=3) return 1;
    ImageParam input(UInt(32),2,"input");
    Var x("x"),y("y");
    Func bounded=BoundaryConditions::repeat_edge(input);
    auto channel=[&](int shift)->Expr {
        auto v=[&](Expr xx,Expr yy){return cast<int32_t>((bounded(xx,yy)>>shift)&255);};
        Expr center=v(x,y);
        Expr mean=(v(x-1,y)+v(x+1,y)+v(x,y-1)+v(x,y+1)+4*center)/8;
        return cast<uint32_t>(clamp(center+(center-mean)/2,0,255));
    };
    Func detail("aksara_halide_detail");
    detail(x,y)=cast<uint32_t>(0xff000000u)|(channel(16)<<16)|(channel(8)<<8)|channel(0);
    detail.vectorize(x,8,TailStrategy::GuardWithIf).parallel(y);
    detail.compile_to_static_library(argv[1],{input},"aksara_halide_detail",Target(argv[2]));
    return 0;
}
