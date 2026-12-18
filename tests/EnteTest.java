// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Ente albums. The crypto is checked against output from libsodium itself, and the album against a synthetic
 * album that libsodium encrypted: a real album's shape, with videos, live photos, deleted and unreadable files.
 */
public final class EnteTest {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static Http.Response ok(String url, String body, String... headers) {
        Map<String, String> map = new java.util.HashMap<>();
        for (int i = 0; i < headers.length; i += 2) map.put(headers[i], headers[i + 1]);
        return new Http.Response(200, url, body.getBytes(StandardCharsets.UTF_8), java.util.Collections.<String>emptyList(), map);
    }

    static Http.Response status(String url, int code) { return new Http.Response(code, url, new byte[0]); }

    // Made by libsodium: kind, chunk size, key, nonce or header, message, encrypted. All hex.
    static final String[][] VECTORS = {
        {"box", "0", "910f2a4f83eab2f531631139c222ef3f7f6acb7239c2fcafc9ad1324d08d3e1e", "b07261c205bf1a4e31227cd8106bfd32c84cc17c659db7ce", "b69d3e8d92a0a320ebea0c3057dc6bbe06", "3da9fff985590aec5f2b8e0fb5461127d0ecef7e2175e5141940b387078226de76"},
        {"box", "0", "910f2a4f83eab2f531631139c222ef3f7f6acb7239c2fcafc9ad1324d08d3e1e", "2d5d977f90ab82fbb5b43ba0b735e2226651ac648010d77f", "1f64ef5287c0279154f0d8d1f3e36306f356e08afccaed8aa375c38a15c472bc65c796ad51c2985caa41fed94cf62cca", "eadab8ab1076bab433a59d3a16b9097292a6aa9381bc96a0b62a31a421612782087ac997b3281c1a4b93e4a376023d0e6742660bec0bc5185929f36f3cc078e4"},
        {"stream", "100", "910f2a4f83eab2f531631139c222ef3f7f6acb7239c2fcafc9ad1324d08d3e1e", "832ca35bba9cfd1e8838b9345d65e89720b94fb3953236ef", "", "54ddc52e9a7b7eeee19e20e1cfb302fd80"},
        {"stream", "100", "910f2a4f83eab2f531631139c222ef3f7f6acb7239c2fcafc9ad1324d08d3e1e", "4d55cac3032ba6642ef5c9ca0b48110a05c5cb5f488b694b", "9c811adec9c3dfd21dafa5d2648b6c3754", "5e5c07b5f92e9195c2d2b9a27d03f8824c9a2bdd41b7728c5ec4b5f67243a6998a19"},
        {"stream", "100", "910f2a4f83eab2f531631139c222ef3f7f6acb7239c2fcafc9ad1324d08d3e1e", "367a9be8dd108284e9452d8769e89bc3fbe988ce8c9c5bbe", "05ef7bccdcfa5801c7776aa36f168e8965c0f73c97e4d29b877cf6705b059f959de1f21a1f3fab8ab2bdbf5fc904259474bb882e94813f2cc1c138068898f2a4a389121115018faf6a58e218f4e1ad75e96d2fdb1a8bb94c5a9ae54bb80b44b800398b7db75c503e3508f412ecf8e36756cd15ebc011750498203ace8614eab4078c775ca4353b803404c04bd6a3abc5810f170ba49658afa9d2803bfff2f8d3dbf513e62bd14123b965175b9559b685615cbc8b2f557437d18e52af793fead8a567c4e3a8a8a3ac", "4902ce83151a565b76b0bc431d9a94d8a734cb14ed36297e5228e0bddfab6feb844fb69064d8606291f3ce4673639e5de8a255c9fc6ce2bc782fee9559f0a4063d146e1e4a4dd0d1b689756d2854e634ea2a1c2681a87f297590e3f95154e23e94d13270ba01b87073f386ed065f4c874aed48629f9baaede001c9972bffd43433fee3eed6b3a9559e0e6311274ae8262f77585d33dbd646f0d0a720395a6ad98516ca115614e6c9db8274deeba3dc6c0809ff9f4d08c5aa14a81d5fd86f03e44c96bd0bf70997cc8e59f22b9ee4bd4ad04f31704d89132d55eace2d07ceff666247a5c9e1f63ef62baa"},
        {"stream", "100", "910f2a4f83eab2f531631139c222ef3f7f6acb7239c2fcafc9ad1324d08d3e1e", "05481e1c541861cf0c1e59958c09f083d4b368342996da14", "ac2d693e55d0e323ec39cc91ff71a3237cc799653e7e9f094318498a0d249fa3493f6fd1a2aa33f07bbb0c4aa3c48b2586eab16b7cf1f0fb50a2df05a3f8860254ea1814dd30c19bd57944980cc4810fd35df44bc018f71ce35861afc59ac3bc8a7f807a8f7fe3099efc28a28faf10dfc2843bac66daa980904793b106f01ecbf871de2e4f40dd925b983293d9256bcdfddcbc203cf52f0896d6794293ffd4b685e379dfbc9c7aa3e7b9002c2be9be870d8151cddbe5d1b97d467f7fda964ddb574ff8c12f3f20c060ccdbf5fa930be5b2ee61715d271304c0bc1ae4df6125ef236367d01c8500a286b56b98237d9ad2ade359f1a36f5f8c6ac6", "12e563fbd10a35839c8ea5a2986e5dd8033b65edb07e04f3d147cbcf84d361206a64abf0a4e0665aa4533447e94a795e61bd8c7a1c57778bbeda3fa9b1de3388e653b579fb391ee8eb239edbd68d78bbb3b06b106249f58037a713ad8f8e7f68b6efab5eaa79f40dfd4223dd147db3d5d935b9762ceecd87ec0f00d41b6be4a23b1e6e5407e54d54d9fa7ecab34ddb10c29d6d96167ce55fc280fbe5ba468516751a5164cd287cc847e242bba05b515f9f8cb095e5bfb86a3c88bc7a58dffb050a1d34448bbe807bdb1d2403d34e9db91fbb7ae1a2af9257ef055d4166e27f3a4dc8300c9ab6d243229b76d423a29d5d1435efebacc9af4bae13b5d7c1decb08206a99b9abad9dbac2d606281eb693b5e7b07e725f531ea2e8ac9f1e8dd6e86b2cfac8c29ec9059606c05949b6"}
    };

    // A synthetic album, encrypted with libsodium. Files 101 to 109, see below.
    static final String LINK = "https://albums.ente.com/?t=FIXTURETOKEN#HYbXdxMTuFviqabik161eXcNg9uz1qrvVGv4rquAyzTr";
    static final String LINK_HEX = "https://albums.ente.io/FIXTURETOKEN#f5d3097ef1d636739b88b0f45065dec77ae1276a4f1d34d7e398c989e0958569";
    static final String OTHER_KEY_LINK = "https://albums.ente.com/?t=FIXTURETOKEN#BJHaaqoiTZe6ZvuPuNX4jHyDhDcis98QSHhymAi1ZGtt";
    static final String INFO = "{\"collection\":{\"id\":1,\"encryptedKey\":\"x\",\"keyDecryptionNonce\":\"x\",\"name\":\"\",\"encryptedName\":\"17LX7zu6ZmTjJyRKffMTqNDzhzT1GwVeQnYT9OE=\",\"nameDecryptionNonce\":\"HLOAJeJuwWHvfAAa5gWmeTrV7143knLL\",\"type\":\"album\",\"publicURLs\":[{\"enableDownload\":true,\"passwordEnabled\":false}]}}";
    static final String PAGE1 = "{\"diff\":[{\"id\":101,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"QGpgisWcHh2puY5HGCxlGLvpg5V40goaaHrhx1//mTMY3EZKEE9lU+Ju+mWKzevQ\",\"keyDecryptionNonce\":\"Vjh/y6si5/xMPrT4FAyq7RV423qSVOrM\",\"file\":{\"decryptionHeader\":\"Gc9x6e/GIWEZSKS/9PsFQllY2RkotEAD\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"7UFvUB4OnoSAgtvSczuzNg6WX/UW5ogu\",\"size\":0},\"metadata\":{\"encryptedData\":\"RnMAz+U1up62ptC0nxPXk8iW1npFn3bmPvMo5/0L02GDhYM0eJBnRlZsFAzPFyHjXUlVZriF5GLUxzALDAbSk57qQHjswt+E55cxhjtyMh9AytTX8x1f8qo+pGVLo9qRK3cN5xRd0ZtwMPad8C5/sxq7sA==\",\"decryptionHeader\":\"acfEcL+s60a75hUcKAorrwdnH+tHjQ28\",\"size\":0},\"isDeleted\":false,\"updationTime\":1010,\"info\":{\"fileSize\":5000,\"thumbSize\":100},\"pubMagicMetadata\":{\"version\":1,\"count\":2,\"data\":\"UIwE7Vc1NFwXFiE9XTQzeJ8TWu0d9d6xq+Q3/ATL+ItewVRr\",\"header\":\"3QrroY9o/kjRC6/1xtkHixbB4ibogEmO\"}},{\"id\":102,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"ZJNESTs+v67ZPfF7E1JYb9TA4PoERp4P/FXZZHX3/UOhnhXR0k4USLwKdRaSfS+m\",\"keyDecryptionNonce\":\"0ijonYMtWsHedKsq8VklG8MH5BiQuLEN\",\"file\":{\"decryptionHeader\":\"YNddooytu87P1qU8EWkgQ9TlhlE3hxgu\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"Z5Wr4W8ua8Hm2LecOfUu+cC/NKWUblPD\",\"size\":0},\"metadata\":{\"encryptedData\":\"qHaAtLvlabnQof3JNCEcei3IpnR/ExWtcb6jbIp29+9dnImXQ4J04kZWosCeZtXlo/bujM2YwTqa7yddzK2RnaSdfxmznx2wvtnUjFkiiYMbqcUG1aKWr9S7a9HjS3FRNwUVpmAdIiL/5rSXuXiuv2kf+q8=\",\"decryptionHeader\":\"D9pYtOoDcxeqTTVZ/7v/ORFsnPCu5BS4\",\"size\":0},\"isDeleted\":false,\"updationTime\":1020,\"info\":{\"fileSize\":5000,\"thumbSize\":100},\"pubMagicMetadata\":{\"version\":1,\"count\":2,\"data\":\"qSfSLpa5Eou5UZFsfX5maZm4tyT/hrcc7hKNg0E71d+z8vBC\",\"header\":\"N7kJcT3rM7hrhhpnjCXiwWmH30mv53oi\"}},{\"id\":103,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"TmtTyj33unnNw6H5cHpcjYcK1jiTSJkSqh7GfVw1n43Likfp+FD5INQ4W5QGJSOD\",\"keyDecryptionNonce\":\"gGyRq+808KNkpV2SxWPVUGtIc6LKgLQR\",\"file\":{\"decryptionHeader\":\"BbZxRB+1fgiIfrm4TTrumY2VeLLZMV4l\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"PEXaXw6hc9yinTnvIPRPNDF4jCqpJt5x\",\"size\":0},\"metadata\":{\"encryptedData\":\"9NdmO2ktKTRsmif9/Zi48V4ardjtwn2M6CEwfQmWmbdT6y0RDLBQj0PCdofggKY8hWXEJohDXLnYVmkKukr0X6eZ7GgUEWLuO6zS/BgGSSWtLA/P/to5mCbDn7SDiX5YwXo9WVdCdetwT9Gzezi0eiBkcw==\",\"decryptionHeader\":\"apK9HhYXJuhlexWyaO2fOWy1ikelvnlK\",\"size\":0},\"isDeleted\":false,\"updationTime\":1030,\"info\":{\"fileSize\":5000,\"thumbSize\":100}},{\"id\":104,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"d9vGWnIUd5gy6uiBHyrdh4Dlx/WleDass22a4B3XPHxBrFMElycHYUcec/tPkcGO\",\"keyDecryptionNonce\":\"hmRcATMVKCYvuB3PdctwTSZKoXfrM7IU\",\"file\":{\"decryptionHeader\":\"ghgTIwm04+ut68yBP8kPaNMPYzhPAd7g\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"U7/p172N7Jqe3wkzYDqJ8ph50g7KielM\",\"size\":0},\"metadata\":{\"encryptedData\":\"FcXKqIGCYIGgND0aUV+cvJAN1+XJnW7v9rIvsE4leFCikRWTeJorgKYFQb7XOG5IwiCNQ3xDBoZVBnxmDR8D4dO02hwsWMbZmKv4/KKSl1j6oTuUJRIpWUFx+Z+TmepoBi54EqRmOl+vkOEUotGqcBHn7IMnJQ==\",\"decryptionHeader\":\"0WZM+KGp2wtinLwnpRG57Voh0rYt/NX5\",\"size\":0},\"isDeleted\":false,\"updationTime\":1040,\"info\":{\"fileSize\":5000,\"thumbSize\":100}}],\"hasMore\":true}";
    static final String PAGE2 = "{\"diff\":[{\"id\":105,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"sCN81kTR91M3frEMBQeG1F1ILiXrvFacg5vucTLnmgq2c2g3M2a+SV0aJBkD8hdo\",\"keyDecryptionNonce\":\"a1voJ3ZCJn89r6hkfUR2vBslh5aiHRsJ\",\"file\":{\"decryptionHeader\":\"yaJiduTgUoBArRnhOW0wnzb+gY8ugvpk\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"+xKmJ2lFzVOpCKxP1cV1hoWy9Vxunpn0\",\"size\":0},\"metadata\":{\"encryptedData\":\"C7mOrsAioSq8IX4dCCioIpSK1xC2V0/lbw4x3RugbjaaCHCO8A3VcgO4yOMmx9gAfR+2dRRj2Y1B3hjF2EdB8IdBHVH2TZOirW6kMOSgxl6B/PRyA4pdganjX58W9P4b3DYTPaFZ0oEdGOa76C/5fo/W0NnXBw==\",\"decryptionHeader\":\"EIojXBY77rD9QRAEnUz9RKJZvkgsOfA3\",\"size\":0},\"isDeleted\":false,\"updationTime\":1050,\"info\":{\"fileSize\":31457280,\"thumbSize\":100}},{\"id\":106,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"WnHQrzucvV1wM9A82ha7w4EBh+UV7e1X6vB1luQfAdAL2tfkj+RtJ01nBu6stTn2\",\"keyDecryptionNonce\":\"Ykqv0XiLGQy+JfHdylpv3/eDVnoFV0q1\",\"file\":{\"decryptionHeader\":\"JhjFBEUc3HI2UwWu8JWDT+LPk10KaoM3\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"4996rkKg0yccxSRh4mq8xBypyFnmph5B\",\"size\":0},\"metadata\":{\"encryptedData\":\"i4fXVaoboIhrbrt9dCaAP1D0jF4i29YR4gjbdMYiDbV2+7IhbayY0mIvFFpFG8vJDtzxHMnYyIUtn6SMxPbQcWZgIAvqBA+yrQu7CXU7kP4FH0m7CbBfc66DW+hgzkzp2CauQwyEvJgFTJ0+RvTb1U5mKf5n6g==\",\"decryptionHeader\":\"Du44IaACZMH5BKRRvExQwmMYaGh9bpDc\",\"size\":0},\"isDeleted\":true,\"updationTime\":1060,\"info\":{\"fileSize\":5000,\"thumbSize\":100}},{\"id\":107,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"JfVI0PlU2s643VWpHp5k9YC7zNflUOjF37uLu5QKElaJNHai+X3KsMzvcmF4jn2z\",\"keyDecryptionNonce\":\"sG/xpIJIqpY7lq8dfcTP8nx3rEY5Qqin\",\"file\":{\"decryptionHeader\":\"v1v+4Zu3VblI4b1sAH5Qk9FaEadQlQ4L\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"3S81ivG6sRGybKEJycVbS4tctQDzX/7d\",\"size\":0},\"metadata\":{\"encryptedData\":\"iH+iGXS5tCVkc6dzibcOG8rW0UqEoPcUdz4L+wxBS0h1XEF+BJL7FoaTKeoUXZqFWgyrJvqq8CrqQ03jcU7mjDNsUSi1Y5Z3hlWlF4n2xkvRgWNd1iADNhXOvzmwQHDRI62qIIc5FTsUE65MiXL5rwFvaI4h\",\"decryptionHeader\":\"VAVyHliKygFFvMOwN9iJx62Bixe7oXoa\",\"size\":0},\"isDeleted\":false,\"updationTime\":1070,\"info\":{\"fileSize\":5000,\"thumbSize\":100},\"pubMagicMetadata\":{\"version\":1,\"count\":2,\"data\":\"EOBMvy8P9nTOXF8tj5JKXbLFuVmRJE+ODP4dVOk20jmE/XjZoAslpRekWujgLAOs6exzuZiLAspO3ks/XXhL\",\"header\":\"UO9HzKQsxasoXXfLI+mi+RAxDFRM9sHe\"}},{\"id\":108,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"vQSvuZjzTI7Xw2jjWTCT3l6vNdPbTeMLPcOGleD65/uaHZVfA1z92ZHV2uCgyMYV\",\"keyDecryptionNonce\":\"ViB/wnf2/CoO9SMDFtNy37u6hKd3XrlB\",\"file\":{\"decryptionHeader\":\"fF50ySlX7o5BT32ZF53Ik6c8GF7NqpW9\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"+0DRZ+8gR9r5KNH6nQE9yCjt2UeU752d\",\"size\":0},\"metadata\":{\"encryptedData\":\"G+84t5L0T8yCPJWfUK78tfslnr0pwcpo+tb/aItzDKN3ZyCZGsNnegBjpCHVhaw32nsTOc7o/AkxVLCpLUii0Yhdyfc8XUnS8e1TbSMJ2K10by4BytFRbmCYoBf85By5PRuIdMtZ+yKVxlL++gpo4JLAEeGFSG++\",\"decryptionHeader\":\"+IXAxMOXh7BtQ/0BKrDCYmchx1u++who\",\"size\":0},\"isDeleted\":false,\"updationTime\":1080,\"info\":{\"fileSize\":5000,\"thumbSize\":100}},{\"id\":109,\"ownerID\":1,\"collectionID\":1,\"encryptedKey\":\"qojvZjwDNRsUB9CEq6SEPL+c/PTNHPWiMtYbObsSWrSpq3aHimnBvuhW8GNCIFDq\",\"keyDecryptionNonce\":\"sN2hzlGPI2WzQhrsz5IwIvtSVu0kAqsk\",\"file\":{\"decryptionHeader\":\"T5ru3L5nm6vmR4XlX2ryenaaF4sLjE2N\",\"size\":0},\"thumbnail\":{\"decryptionHeader\":\"BBgU6aMMShdZBhbzvl5S2Z3u9JG+UX9F\",\"size\":0},\"metadata\":{\"encryptedData\":\"qQJ/8SvDQ386PvLiVWZh2OyZnR96pBChs16tqeVNLy1A46HCqWqC5AJXRgXBejwgfjG3xfzIe0KsbjiQRxNDRMQbrSFbQHbMDihptYEELs/xEfG/7cN5ESL5grzTk0T4kKD6wEmYENaC5JPPkyGOq+7fOlsp\",\"decryptionHeader\":\"jGdWt3koQd8kzK0NbmQHajzFg5JiAd4T\",\"size\":0},\"isDeleted\":false,\"updationTime\":1090,\"info\":{\"fileSize\":5000,\"thumbSize\":100}}],\"hasMore\":false}";
    // File ID, encrypted preview, encrypted original. The payloads are "THUMBNAIL-ID" and "ORIGINAL-ID".
    static final String[][] BLOBS = {
            {"101", "Y8Si4LN9R+MY+avqV3Gd7MoL00w8z7ohyHQF0YZv", "o1V/Rwen+Gm4hEVn7GCI9vh967so2BZAEgISapI="},
            {"102", "rNHzEi/L//bPn37ANj3iCBtAJQPypaCsIW0k/ePp", "IscRqYj9zabixs5Pe2szVzspYeWiqvYMFBZVkzM="},
            {"103", "0FGxzs+UvjXOesxNoAWG4yON9zceq9WnozCvsixo", "8UinXhjEcl3y62zqR7T2xh2YLqFVTI0iPizaj1A="},
            {"104", "rxzM3nLdcIVXWWv1cyNlxwAzUFP3+mb9wXKojFWM", "rUpHP1T0VBE/UtbghRhUbJJx1wHqGHB0Lkq+mC8="},
            {"105", "/lPsYGmz6/stnrZNOXwZBgCMfotFFFWxLxDF1k3o", "2+OZcX5soeirXVujHdEBrhjQDlCTPO7UUE7KbyE="},
            {"106", "mH12M5WhlC17sc+5lhCepcuckqq+cDSAwclq0i/0", "XRrQLvXhcgcJtm9dbbTSzPvx+k5x9pqBM5A2F8E="},
            {"107", "XwXrkVMUZso7+FK2qjWIa5DQed6pM4y1WwmL9L6P", "kf0FRgsLgOTCjv8dSpai8bDsp+XmYrL6nlmn+kk="},
            {"108", "9/NNbRH4U4PS76PVrZziTl8ViZmmQmcZzBX4wvzM", "/Eknf8cClCPQB+dCuPgtq/aKzdqoshX5Ks0TFBo="},
            {"109", "B9LvUFVNMmNjxqXjP7gCVA/4orGVDy6eGknKJu6Z", "rN7azjbMYsMh8ERTaDHytqH/D1efR3vzwwfD2H4="}
    };

    static String blob(String id, boolean original) {
        for (String[] row : BLOBS) if (row[0].equals(id)) return row[original ? 2 : 1];
        return null;
    }

    /** Answers like Ente: the album endpoints, then encrypted files, recording every call. */
    static NewSourcesTest.Fake ente(final String deviceToken, final boolean originalsAllowed) {
        return new NewSourcesTest.Fake(new NewSourcesTest.Answer() {
            @Override public Http.Response answer(String method, String url, String body, Map<String, String> headers) {
                if (url.equals("https://api.ente.com/public-collection/info")) return ok(url, INFO, "x-link-device-token", deviceToken);
                if (url.equals("https://api.ente.com/public-collection/diff?sinceTime=0")) return ok(url, PAGE1);
                if (url.equals("https://api.ente.com/public-collection/diff?sinceTime=1040")) return ok(url, PAGE2);
                for (String[] row : BLOBS) {
                    if (url.equals("https://public-albums.ente.com/preview/?fileID=" + row[0])) return bytes(url, row[1]);
                    if (url.equals("https://public-albums.ente.com/download/?fileID=" + row[0])) {
                        return originalsAllowed ? bytes(url, row[2]) : status(url, 403);
                    }
                }
                return status(url, 404);
            }
        });
    }

    static Http.Response bytes(String url, String base64) {
        return new Http.Response(200, url, EnteCrypto.base64(base64));
    }

    static byte[] hex(String text) { return EnteCrypto.hex(text); }

    static String text(byte[] bytes) { return new String(bytes, StandardCharsets.UTF_8); }

    public static void main(String[] args) throws Exception {
        encodings();
        crypto();
        links();
        album();
        photos();
        errors();
        keeping();
        albumName();
        System.out.println("EnteTest passed");
    }

    static void encodings() {
        check(Arrays.equals(EnteCrypto.base58("2g"), new byte[] {0x61}), "base58 of a single byte");
        check(Arrays.equals(EnteCrypto.base58("111"), new byte[] {0, 0, 0}), "base58 leading ones are zero bytes");
        check(Arrays.equals(EnteCrypto.base58("1StV1DL6CwTryKyV"), hex("0068656c6c6f20776f726c64")), "base58 of hello world with a leading zero");
        check(Arrays.equals(EnteCrypto.base64("AAEC/f7/"), new byte[] {0, 1, 2, (byte) 0xfd, (byte) 0xfe, (byte) 0xff}), "base64");
        check(Arrays.equals(EnteCrypto.base64("QQ=="), new byte[] {'A'}) && Arrays.equals(EnteCrypto.base64("QUI"), new byte[] {'A', 'B'}), "base64 padding is optional");
        for (String bad : new String[] {"0OIl", "ab+c"}) {
            try {
                EnteCrypto.base58(bad);
                check(false, "base58 rejects " + bad);
            } catch (IllegalArgumentException expected) {
                // Zero, O, I, l and + are not in the alphabet.
            }
        }
        try {
            EnteCrypto.base64("a*b=");
            check(false, "base64 rejects *");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    static void crypto() throws Exception {
        for (String[] vector : VECTORS) {
            byte[] key = hex(vector[2]), message = hex(vector[4]), encrypted = hex(vector[5]);
            boolean box = vector[0].equals("box");
            String label = vector[0] + " of " + message.length + " bytes";
            byte[] opened = box ? EnteCrypto.secretboxOpen(encrypted, hex(vector[3]), key)
                : EnteCrypto.streamDecrypt(encrypted, hex(vector[3]), key, Integer.parseInt(vector[1]));
            check(Arrays.equals(opened, message), label + " opens to the message libsodium encrypted");
            // Changing any byte must be caught, in the first chunk's tag or the last chunk's MAC.
            for (int at : new int[] {0, encrypted.length / 2, encrypted.length - 1}) {
                byte[] tampered = encrypted.clone();
                tampered[at] ^= 1;
                try {
                    if (box) EnteCrypto.secretboxOpen(tampered, hex(vector[3]), key);
                    else EnteCrypto.streamDecrypt(tampered, hex(vector[3]), key, Integer.parseInt(vector[1]));
                    check(false, label + " accepted a change at byte " + at);
                } catch (IOException expected) {
                    // Rejected.
                }
            }
            byte[] wrong = key.clone();
            wrong[0] ^= 1;
            try {
                if (box) EnteCrypto.secretboxOpen(encrypted, hex(vector[3]), wrong);
                else EnteCrypto.streamDecrypt(encrypted, hex(vector[3]), wrong, Integer.parseInt(vector[1]));
                check(false, label + " opened with the wrong key");
            } catch (IOException expected) {
                // Rejected.
            }
        }
        // A stream cut at a chunk boundary still has valid chunks but never ends, which must not pass as complete.
        for (String[] vector : VECTORS) {
            if (!vector[0].equals("stream") || hex(vector[4]).length != 250) continue;
            byte[] encrypted = hex(vector[5]);
            byte[] cut = Arrays.copyOf(encrypted, 117 * 2);
            try {
                EnteCrypto.streamDecrypt(cut, hex(vector[3]), hex(vector[2]), Integer.parseInt(vector[1]));
                check(false, "A stream without its final chunk is not complete");
            } catch (IOException expected) {
                // Truncated.
            }
        }
    }

    static void links() {
        EnteCrypto.base58("7GxwAVjjpB3LDBhcWwPEwofqFUAoEGqtKUL2UWqSgyFz");
        Ente.Link link = Ente.parts(LINK);
        check(link.token.equals("FIXTURETOKEN") && link.key.length == 32, "Token from ?t= and a 32 byte key from base58");
        Ente.Link hexLink = Ente.parts(LINK_HEX);
        check(hexLink.token.equals("FIXTURETOKEN") && Arrays.equals(hexLink.key, link.key), "Token from the path and a hex key give the same key");
        check(Sources.sourceOf(LINK) == Album.Source.ENTE && Sources.sourceOf(LINK_HEX) == Album.Source.ENTE, "Both links route to Ente");

        String[] broken = {
            "https://albums.ente.com/?t=FIXTURETOKEN",                    // no key
            "https://albums.ente.com/?t=FIXTURETOKEN#",                   // empty key
            "https://albums.ente.com/#7GxwAVjjpB3LDBhcWwPEwofqFUAoEGqtKUL2UWqSgyFz",  // no token
            "https://albums.ente.com/?t=FIXTURETOKEN#7GxwAVjjpB3LDBhcWwPEwofqFUA",     // key cut short
            "https://albums.ente.com/?t=FIXTURETOKEN#0OIl0OIl0OIl",                    // not base58
            "https://albums.ente.com/",
        };
        for (String bad : broken) {
            try {
                Sources.sourceOf(bad);
                check(false, "Rejects " + bad);
            } catch (IllegalArgumentException expected) {
                check(!expected.getMessage().contains("FIXTURETOKEN"), "The message does not repeat the link");
            }
        }
        // A custom domain has the same link shape, with the token in ?t= and a full key.
        String key = LINK.substring(LINK.indexOf('#'));
        check(Sources.sourceOf("https://photos.example.org/?t=FIXTURETOKEN" + key) == Album.Source.ENTE, "Custom domain routes to Ente");
        check(Ente.parts("https://photos.example.org/?t=FIXTURETOKEN" + key).token.equals("FIXTURETOKEN"), "Custom domain token");
        // Other services and unrelated links are not mistaken for Ente.
        for (String other : new String[] {"https://photos.ente.com/?t=FIXTURETOKEN#abc", "https://albums.example.org/?t=FIXTURETOKEN#abc",
            "https://photos.example.org/FIXTURETOKEN" + key, "https://photos.example.org/?x=FIXTURETOKEN" + key}) {
            try {
                Sources.sourceOf(other);
                check(false, "Not Ente: " + other);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("Ente"), "The supported list names Ente");
            }
        }
    }

    static void album() throws Exception {
        NewSourcesTest.Fake http = ente("device-1", true);
        Ente ente = new Ente(http);
        List<Album.Photo> photos = ente.load(LINK);
        // Newest first. 107 was edited to a later date. 103 is a video, 106 was deleted and 108 cannot be opened.
        List<String> ids = new ArrayList<>();
        for (Album.Photo photo : photos) ids.add(photo.id);
        check(ids.equals(Arrays.asList("en:107", "en:105", "en:104", "en:102", "en:101", "en:109")), "Photos, newest first: " + ids);
        Album.Photo first = photos.get(0), original = photos.get(4);
        check(first.source == Album.Source.ENTE && first.url.equals("FIXTURETOKEN"), "Photo keeps the album token");
        check(first.width == 100 && first.height == 50 && first.taken == 1700009999000L, "Edited date and size from the public metadata");
        check(original.width == 4000 && original.height == 3000 && original.taken == 1700000000000L, "Size and date of an unedited photo");
        check(photos.get(5).width == 0 && photos.get(5).height == 0, "A photo without public metadata has no size");
        for (Album.Photo photo : photos) check(photo.album.equals("Fixture album"), "Every photo carries the album's decrypted name: " + photo.album);
        // The asset ends in whether the original may be used: plain image formats under the size limit only.
        String[] expected = {"en:107=1", "en:105=0", "en:104=0", "en:102=0", "en:101=1", "en:109=1"};
        for (int i = 0; i < expected.length; i++) {
            check(photos.get(i).asset.endsWith(" " + expected[i].substring(7)), expected[i] + " original flag, was " + photos.get(i).asset);
        }
        check(!photos.get(4).asset.contains(LINK.substring(LINK.indexOf('#') + 1)), "The album key is not stored in a photo");

        List<NewSourcesTest.Call> calls = http.to("https://api.ente.com/");
        check(calls.size() == 3, "Info, then two pages of files: " + calls.size());
        for (NewSourcesTest.Call call : calls) check("FIXTURETOKEN".equals(call.headers.get("X-Auth-Access-Token")), "Every call carries the token");
        check(calls.get(0).headers.get("X-Auth-Link-Device-Token") == null, "The first call has no device token yet");
        check("device-1".equals(calls.get(1).headers.get("X-Auth-Link-Device-Token")) && "device-1".equals(calls.get(2).headers.get("X-Auth-Link-Device-Token")),
            "The device token Ente returned is sent back");
        check(calls.get(1).url.endsWith("sinceTime=0") && calls.get(2).url.endsWith("sinceTime=1040"), "Paging continues from the last change");
        for (NewSourcesTest.Call call : http.calls) check(!call.headers.containsValue(LINK.substring(LINK.indexOf('#') + 1)), "The key is never sent");
        check(http.to("https://public-albums.ente.com/").isEmpty(), "Listing downloads no photos");

        ente.load(LINK);
        check("device-1".equals(http.to("https://api.ente.com/").get(3).headers.get("X-Auth-Link-Device-Token")), "Loading again sends the device token from the start");
        check(new Ente(ente("d", true)).load(LINK_HEX).size() == 6, "The hex form of the key opens the same album");
    }

    static void photos() throws Exception {
        NewSourcesTest.Fake http = ente("d", true);
        Ente ente = new Ente(http);
        List<Album.Photo> photos = ente.load(LINK);
        Album.Photo a = find(photos, "en:101"), heic = find(photos, "en:102"), live = find(photos, "en:104"), huge = find(photos, "en:105");

        check(text(ente.fetch(a, 1920, 1080)).equals("ORIGINAL-101"), "A large screen gets the original, decrypted");
        check(http.to("https://public-albums.ente.com/download/?fileID=101").get(0).headers.get("X-Auth-Access-Token").equals("FIXTURETOKEN"), "Download carries the token");
        http.calls.clear();
        check(text(ente.fetch(a, 640, 480)).equals("THUMBNAIL-101"), "A screen no bigger than the thumbnail gets the thumbnail");
        check(http.calls.size() == 1 && http.calls.get(0).url.equals("https://public-albums.ente.com/preview/?fileID=101"), "Only the thumbnail is downloaded");
        http.calls.clear();
        for (Album.Photo photo : new Album.Photo[] {heic, live, huge}) {
            check(text(ente.fetch(photo, 1920, 1080)).equals("THUMBNAIL-" + photo.id.substring(3)), photo.id + " only has a usable thumbnail");
        }
        check(http.to("https://public-albums.ente.com/download/").isEmpty(), "Formats and sizes that cannot be shown are never downloaded");

        // When the owner has turned downloads off, the thumbnail still shows.
        NewSourcesTest.Fake locked = ente("d", false);
        Ente lockedEnte = new Ente(locked);
        Album.Photo blocked = find(lockedEnte.load(LINK), "en:109");
        check(text(lockedEnte.fetch(blocked, 1920, 1080)).equals("THUMBNAIL-109"), "Falls back to the thumbnail when the original is refused");
        check(locked.to("https://public-albums.ente.com/download/").size() == 1, "The original was tried first");

        // Through Sources: shrunk on the device like other full-size services, downloaded once per photo.
        NewSourcesTest.Fake routed = ente("d", true);
        NewSourcesTest.FakeShrinker shrinker = new NewSourcesTest.FakeShrinker();
        Sources sources = new Sources(routed, shrinker);
        Album.Photo viaSources = find(sources.load(LINK), "en:101");
        byte[] shrunk = sources.fetch(viaSources, 1920, 1080, 0);
        sources.fetch(viaSources, 1536, 864, 0);
        check(shrinker.calls.equals(Arrays.asList("12:1920x1080@" + Sources.DEVICE_QUALITY, "12:1536x864@" + Sources.DEVICE_QUALITY)), "Shrunk to each size: " + shrinker.calls);
        check(shrunk.length > 0 && routed.to("https://public-albums.ente.com/download/").size() == 1, "The original downloads once while it is shrunk to successive sizes");
        check(text(sources.fetch(viaSources, 1920, 1080, 0, true)).equals("ORIGINAL-101"), "The native screensaver gets the decrypted file as is");
    }

    static void errors() throws Exception {
        try {
            new Ente(ente("d", true)).load(OTHER_KEY_LINK);
            check(false, "A wrong key is refused");
        } catch (IOException wrong) {
            check(wrong.getMessage().contains("key") && wrong.getMessage().contains("does not match"), "Wrong key message: " + wrong.getMessage());
        }
        String[][] refusals = {{"401", "password"}, {"403", "limit of devices"}, {"410", "turned off or has expired"}, {"404", "turned off or has expired"}, {"500", "HTTP 500"}};
        for (String[] refusal : refusals) {
            final int code = Integer.parseInt(refusal[0]);
            Http http = new NewSourcesTest.Fake(new NewSourcesTest.Answer() {
                @Override public Http.Response answer(String method, String url, String body, Map<String, String> headers) { return status(url, code); }
            });
            try {
                new Ente(http).load(LINK);
                check(false, "HTTP " + code + " is an error");
            } catch (IOException error) {
                check(error.getMessage().contains(refusal[1]), "HTTP " + code + " message: " + error.getMessage());
            }
        }
        // An album with nothing in it, and one where nothing opens.
        final String empty = "{\"diff\":[],\"hasMore\":false}";
        try {
            new Ente(new NewSourcesTest.Fake(new NewSourcesTest.Answer() {
                @Override public Http.Response answer(String method, String url, String body, Map<String, String> headers) {
                    return ok(url, url.contains("/info") ? INFO : empty);
                }
            })).load(LINK);
            check(false, "An empty album is an error");
        } catch (IOException error) {
            check(error.getMessage().contains("No photos found"), "Empty album message: " + error.getMessage());
        }
    }

    static File tempDir() throws IOException {
        File dir = java.nio.file.Files.createTempDirectory("ente-cache-test").toFile();
        dir.deleteOnExit();
        return dir;
    }

    static void deleteAll(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File file : files) file.delete();
        dir.delete();
    }

    static int photoDownloads(NewSourcesTest.Fake http) {
        return http.to("https://public-albums.ente.com/download/").size() + http.to("https://public-albums.ente.com/preview/").size();
    }

    /** Photos are kept once downloaded, so going round the album again costs no data. */
    static void keeping() throws Exception {
        // The cache by itself.
        File dir = tempDir();
        try {
            EnteCache cache = new EnteCache(dir, 250);
            String a = EnteCache.key("en:1", 100, 50), b = EnteCache.key("en:2", 100, 50), c = EnteCache.key("en:3", 100, 50);
            check(a.equals("en-1-100x50") && EnteCache.key("en:../x", 1, 1) == null && EnteCache.key("xx:1", 1, 1) == null && EnteCache.key("en:", 1, 1) == null,
                "Keys are plain, and anything that could leave the folder has none");
            check(cache.get(a) == null && cache.get(null) == null, "Nothing is kept at first");
            byte[] hundred = new byte[100];
            Arrays.fill(hundred, (byte) 7);
            cache.put(a, hundred);
            check(Arrays.equals(cache.get(a), hundred), "A kept photo comes back unchanged");
            // Over the limit, the one used longest ago goes first, and reading counts as use.
            new File(dir, a + ".jpg").setLastModified(System.currentTimeMillis() - 30_000);
            cache.put(b, hundred);
            new File(dir, b + ".jpg").setLastModified(System.currentTimeMillis() - 20_000);
            check(cache.get(a) != null, "Reading refreshes it");
            cache.put(c, hundred);
            check(cache.get(b) == null && cache.get(a) != null && cache.get(c) != null, "The least recently used photo goes when the limit is passed");
            cache.put(EnteCache.key("en:9", 1, 1), new byte[300]);
            check(cache.get(EnteCache.key("en:9", 1, 1)) == null, "A photo bigger than the whole limit is not kept");
            check(!new File(dir, "en-9-1x1.tmp").exists(), "No half-written files are left");
            EnteCache.clear(dir);
            check(cache.get(a) == null && cache.get(c) == null, "Clearing removes them");
        } finally {
            deleteAll(dir);
        }

        // Through Sources: a second pass, even after a restart, downloads nothing.
        dir = tempDir();
        try {
            NewSourcesTest.Fake http = ente("d", true);
            NewSourcesTest.FakeShrinker shrinker = new NewSourcesTest.FakeShrinker();
            Sources first = new Sources(http, shrinker);
            first.useEnteCache(dir);
            List<Album.Photo> photos = first.load(LINK);
            for (Album.Photo photo : photos) first.fetch(photo, 1920, 1080, 0, true);
            int once = photoDownloads(http);
            check(once == photos.size(), "One download per photo on the first pass: " + once);
            for (Album.Photo photo : photos) first.fetch(photo, 1920, 1080, 0, true);
            check(photoDownloads(http) == once, "The second pass downloads nothing");
            Sources restarted = new Sources(http, shrinker);
            restarted.useEnteCache(dir);
            for (Album.Photo photo : photos) restarted.fetch(photo, 1920, 1080, 0, true);
            check(photoDownloads(http) == once, "Nor after a restart");
            for (Album.Photo photo : photos) first.fetch(photo, 1280, 800, 0, true);
            check(photoDownloads(http) == once + photos.size(), "Another screen size is a different picture and downloads once");
            // Without a cache, as before: every fetch of a new photo downloads.
            NewSourcesTest.Fake plainHttp = ente("d", true);
            Sources plain = new Sources(plainHttp, shrinker);
            for (Album.Photo photo : plain.load(LINK)) plain.fetch(photo, 1920, 1080, 0, true);
            for (Album.Photo photo : plain.load(LINK)) plain.fetch(photo, 1920, 1080, 0, true);
            check(photoDownloads(plainHttp) == 2 * photos.size(), "Without it every pass downloads again: " + photoDownloads(plainHttp));
        } finally {
            deleteAll(dir);
        }

        // The whole plugin, going round a six photo album more than twice.
        dir = tempDir();
        try {
            int passes = 15;
            NewSourcesTest.Fake kept = ente("d", true), uncached = ente("d", true);
            int[] counts = new int[2];
            Object[][] runs = {{kept, dir, 0}, {uncached, null, 1}};
            for (Object[] run : runs) {
                NewSourcesTest.Fake http = (NewSourcesTest.Fake) run[0];
                NativeTest.Host host = new NativeTest.Host();
                GooglePhotosPlugin plugin = new GooglePhotosPlugin(http, new NewSourcesTest.FakeShrinker(), new NativeTest.FakeDecoder(), (File) run[1]);
                plugin.start(host, NativeTest.settings(LINK));
                try {
                    Thread.sleep(600);
                    for (int i = 0; i < passes; i++) {
                        plugin.execute("next", java.util.Collections.<String, Object>emptyMap());
                        Thread.sleep(200);
                    }
                    counts[(Integer) run[2]] = photoDownloads(http);
                    check(http.to("https://api.ente.com/public-collection/info").size() == 1, "The album is listed once, not at every photo");
                } finally {
                    plugin.stop();
                }
            }
            check(counts[0] <= 6, "Six photos, shown many times, download at most once each: " + counts[0]);
            check(counts[1] > 2 * counts[0], "Without keeping them it downloads far more: " + counts[1] + " against " + counts[0]);
            File[] files = dir.listFiles();
            check(files != null && files.length >= 1 && files.length <= 6, "Photos are kept in the folder");

            // Turning the setting off deletes them and downloads as before.
            NewSourcesTest.Fake http = ente("d", true);
            NativeTest.Host host = new NativeTest.Host();
            GooglePhotosPlugin plugin = new GooglePhotosPlugin(http, new NewSourcesTest.FakeShrinker(), new NativeTest.FakeDecoder(), dir);
            Map<String, Object> off = NativeTest.settings(LINK);
            off.put("keepEntePhotos", false);
            plugin.start(host, off);
            try {
                Thread.sleep(600);
                File[] left = dir.listFiles();
                check(left == null || left.length == 0, "Turning it off deletes what was kept");
                plugin.execute("next", java.util.Collections.<String, Object>emptyMap());
                Thread.sleep(300);
                File[] after = dir.listFiles();
                check(after == null || after.length == 0, "Nothing is kept while it is off");
            } finally {
                plugin.stop();
            }
        } finally {
            deleteAll(dir);
        }
    }

    /** The album's name reaches the screen only when asked for. */
    static void albumName() throws Exception {
        for (boolean show : new boolean[] {true, false}) {
            NativeTest.Host host = new NativeTest.Host();
            GooglePhotosPlugin plugin = new GooglePhotosPlugin(ente("d", true), new NewSourcesTest.FakeShrinker(), new NativeTest.FakeDecoder());
            Map<String, Object> settings = NativeTest.settings(LINK);
            settings.put("showAlbumName", show);
            plugin.start(host, settings);
            try {
                Native.Screen screen = NativeTest.screenOf(host.factory);
                for (int waited = 0; (screen.scene() == null || screen.scene().isMessage()) && waited < 50; waited++) Thread.sleep(100);
                check(screen.scene() != null && !screen.scene().isMessage(), "A photo is on screen");
                String shown = screen.scene().current.album;
                check(show ? shown.equals("Fixture album") : shown.isEmpty(), "Album name " + (show ? "shown" : "hidden") + ": '" + shown + "'");
                // Changing the setting redraws the photo on screen without waiting for the next one.
                settings.put("showAlbumName", !show);
                plugin.configure(settings);
                for (int waited = 0; screen.scene().current.album.isEmpty() != show && waited < 50; waited++) Thread.sleep(100);
                check(screen.scene().current.album.isEmpty() == show, "Toggling the setting changes the photo on screen");
            } finally {
                plugin.stop();
            }
        }
    }

    static Album.Photo find(List<Album.Photo> photos, String id) {
        for (Album.Photo photo : photos) if (photo.id.equals(id)) return photo;
        throw new AssertionError("No " + id);
    }
}
