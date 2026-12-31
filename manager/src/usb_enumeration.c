#include "usb_enumeration.h"

#include <ctype.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static const char *skip_ws(const char *p) {
    while (*p && isspace((unsigned char)*p)) {
        p++;
    }
    return p;
}

static int parse_schema_version(const char *json, int *ver) {
    const char *p = strstr(json, "\"schema_version\"");
    if (p == NULL) {
        return -1;
    }
    p = strchr(p, ':');
    if (p == NULL) {
        return -1;
    }
    p++;
    return sscanf(skip_ws(p), "%d", ver) == 1 ? 0 : -1;
}

static int parse_string_field(const char *obj, const char *key, char *out, size_t outlen) {
    char pat[48];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(obj, pat);
    if (p == NULL || p > obj + strlen(obj)) {
        return -1;
    }
    p = strchr(p, ':');
    if (p == NULL) {
        return -1;
    }
    p = skip_ws(p + 1);
    if (*p != '"') {
        return -1;
    }
    p++;
    size_t o = 0;
    while (*p && *p != '"') {
        if (o + 1 < outlen) {
            out[o++] = *p;
        }
        p++;
    }
    out[o] = '\0';
    return 0;
}

static int parse_int_field(const char *obj, const char *key, int *val) {
    char pat[48];
    snprintf(pat, sizeof(pat), "\"%s\"", key);
    const char *p = strstr(obj, pat);
    if (p == NULL) {
        return -1;
    }
    p = strchr(p, ':');
    if (p == NULL) {
        return -1;
    }
    return sscanf(skip_ws(p + 1), "%d", val) == 1 ? 0 : -1;
}

static const char *object_end(const char *obj) {
    int depth = 0;
    const char *p = obj;
    int in_str = 0;
    for (; *p; p++) {
        if (in_str) {
            if (*p == '\\' && p[1]) {
                p++;
                continue;
            }
            if (*p == '"') {
                in_str = 0;
            }
            continue;
        }
        if (*p == '"') {
            in_str = 1;
            continue;
        }
        if (*p == '{') {
            depth++;
        } else if (*p == '}') {
            depth--;
            if (depth == 0) {
                return p + 1;
            }
        }
    }
    return NULL;
}

static int parse_interface(const char *obj, usb_iface_record_t *iface) {
    memset(iface, 0, sizeof(*iface));
    if (parse_int_field(obj, "id", &iface->id) != 0) {
        return -1;
    }
    if (parse_int_field(obj, "interface_class", &iface->interface_class) != 0) {
        return -1;
    }
    if (parse_int_field(obj, "interface_subclass", &iface->interface_subclass) != 0) {
        return -1;
    }
    return 0;
}

static int parse_device(const char *obj, usb_device_record_t *dev) {
    memset(dev, 0, sizeof(*dev));
    if (parse_string_field(obj, "path", dev->path, sizeof(dev->path)) != 0) {
        return -1;
    }
    if (parse_int_field(obj, "vendor_id", &dev->vendor_id) != 0) {
        return -1;
    }
    if (parse_int_field(obj, "product_id", &dev->product_id) != 0) {
        return -1;
    }
    parse_int_field(obj, "device_class", &dev->device_class);
    const char *ifp = strstr(obj, "\"interfaces\"");
    if (ifp != NULL) {
        ifp = strchr(ifp, '[');
        if (ifp != NULL) {
            ifp++;
            while (dev->interface_count < USB_ENUM_MAX_IFACES) {
                ifp = skip_ws(ifp);
                if (*ifp == ']') {
                    break;
                }
                if (*ifp != '{') {
                    break;
                }
                const char *iend = object_end(ifp);
                if (iend == NULL) {
                    return -1;
                }
                char buf[2048];
                size_t len = (size_t)(iend - ifp);
                if (len >= sizeof(buf)) {
                    return -1;
                }
                memcpy(buf, ifp, len);
                buf[len] = '\0';
                if (parse_interface(buf, &dev->interfaces[dev->interface_count]) == 0) {
                    dev->interface_count++;
                }
                ifp = iend;
                if (*ifp == ',') {
                    ifp++;
                }
            }
        }
    }
    return 0;
}

int usb_enumeration_parse(const char *json, size_t len, usb_enumeration_t *out) {
    memset(out, 0, sizeof(*out));
    if (json == NULL || len == 0 || len > USB_ENUM_MAX_JSON) {
        return -1;
    }
    if (parse_schema_version(json, &out->schema_version) != 0) {
        return -1;
    }
    if (out->schema_version != USB_ENUM_SCHEMA_VERSION) {
        return -2;
    }
    const char *devp = strstr(json, "\"devices\"");
    if (devp == NULL) {
        return -1;
    }
    devp = strchr(devp, '[');
    if (devp == NULL) {
        return -1;
    }
    devp++;
    while (out->device_count < USB_ENUM_MAX_DEVICES) {
        devp = skip_ws(devp);
        if (*devp == ']') {
            break;
        }
        if (*devp != '{') {
            return -1;
        }
        const char *dend = object_end(devp);
        if (dend == NULL) {
            return -1;
        }
        char buf[16384];
        size_t dlen = (size_t)(dend - devp);
        if (dlen >= sizeof(buf)) {
            return -1;
        }
        memcpy(buf, devp, dlen);
        buf[dlen] = '\0';
        if (parse_device(buf, &out->devices[out->device_count]) != 0) {
            return -1;
        }
        out->device_count++;
        devp = dend;
        if (*devp == ',') {
            devp++;
        }
    }
    return 0;
}