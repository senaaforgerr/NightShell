set -e

export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/system/bin:/system/xbin
export HOME=/root
export LANG=C.UTF-8
export DEBIAN_FRONTEND=noninteractive
[ -n "$TERM" ] || export TERM=xterm-256color

if [ ! -s /etc/resolv.conf ]; then
    {
        echo "nameserver 8.8.8.8"
        echo "nameserver 1.1.1.1"
    } > /etc/resolv.conf
fi

# fix linker warning
if [ ! -f /linkerconfig/ld.config.txt ]; then
    mkdir -p /linkerconfig
    touch /linkerconfig/ld.config.txt
fi

if [ "$#" -eq 0 ]; then
    if [ ! -f /etc/nightshell_provisioned ]; then
        echo "NightShell: first boot setup - apt update, apt upgrade, installing curl git"
        if apt-get update \
            && apt-get -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold -y upgrade \
            && apt-get -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold -y install --no-install-recommends curl git ca-certificates; then
            touch /etc/nightshell_provisioned
            echo "NightShell: first boot setup finished"
        else
            echo "NightShell: first boot setup failed, will retry next session"
        fi
    fi

    . /etc/profile 2>/dev/null || true
    export PS1='\u@nightshell:\w\$ '
    cd "$HOME" || true
    if [ -f /initrc ]; then
        . /initrc
    fi

    shell_bin=/bin/bash
    case "${RETERM_LOGIN_SHELL:-0}" in
        1)
            if [ ! -x /bin/bash ]; then
                apt-get -y install bash || true
            fi
            if [ -x /bin/bash ]; then
                shell_bin=/bin/bash
            else
                echo "NightShell: bash is not available, falling back to default shell"
                shell_bin=/bin/sh
            fi
            ;;
        2)
            shell_bin=/bin/sh
            ;;
        3)
            shell_bin=/bin/dash
            ;;
    esac
    exec "$shell_bin"
else
    exec "$@"
fi
