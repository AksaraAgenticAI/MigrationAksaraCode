#include <llama.h>
#include <cstdio>

int main() {
    llama_backend_init();
    const char *info = llama_print_system_info();
    if (info == nullptr || info[0] == '\0') {
        llama_backend_free();
        return 2;
    }
    std::puts(info);
    llama_backend_free();
    return 0;
}
