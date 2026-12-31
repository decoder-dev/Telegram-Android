#!/usr/bin/env python3
"""Strict evidence for the real unsigned-in Intro theme switch only."""
import struct
import zlib
import re
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE="org.telegram.messenger.web"
LIGHT_LABEL="Switch to night theme"
DARK_LABEL="Switch to day theme"
STAGES={"theme-light":LIGHT_LABEL,"theme-dark":DARK_LABEL,
        "theme-old-relaunch":DARK_LABEL,"theme-new":DARK_LABEL}


def require(ok,message):
    if not ok:raise ValueError(message)


def bounds(node,width,height):
    match=re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",node.get("bounds",""))
    require(match is not None,"invalid native theme bounds")
    left,top,right,bottom=map(int,match.groups())
    require(0<=left<right<=width and 0<=top<bottom<=height,"theme target outside actual screenshot")
    return left,top,right,bottom


def theme_node(xml,expected,width,height):
    require(len(xml)<=2*1024*1024 and "<!DOCTYPE" not in xml.upper() and "<!ENTITY" not in xml.upper(),
            "invalid hierarchy document")
    try:root=ET.fromstring(xml)
    except ET.ParseError as error:raise ValueError("invalid native hierarchy XML") from error
    require(root.tag=="hierarchy","wrong hierarchy root")
    matched=[node for node in root.iter("node") if node.get("content-desc") in (LIGHT_LABEL,DARK_LABEL)]
    require(len(matched)==1,"expected exactly one native theme switch")
    node=matched[0]
    require(node.get("package")==PACKAGE and node.get("content-desc")==expected and node.get("enabled")=="true",
            "wrong package/state or unavailable theme control")
    target=bounds(node,width,height)
    parents={child:parent for parent in root.iter() for child in parent}
    current=node
    while current.tag=="node" and current.get("package")==PACKAGE and current.get("enabled")=="true":
        if current.get("clickable")=="true":
            box=bounds(current,width,height)
            require((box[2]-box[0])<=width//3 and (box[3]-box[1])<=height//3,"theme clickable owner is not a bounded control")
            require(box[0]<=target[0] and box[1]<=target[1] and box[2]>=target[2] and box[3]>=target[3],
                    "clickable parent does not enclose theme switch")
            return {"package":PACKAGE,"label":expected,"bounds":list(target),
                    "clickable_bounds":list(box),"tap":[(target[0]+target[2])//2,(target[1]+target[3])//2]}
        current=parents.get(current,root)
    raise ValueError("theme switch has no actual enabled clickable owner")


def png_samples(image):
    # Android screencap uses noninterlaced RGB/RGBA PNG. Validate CRC and
    # decompress bounded rows; sample peripheral background, not icon/animation.
    require(image[:8]==b"\x89PNG\r\n\x1a\n" and len(image)<=32*1024*1024,"invalid screenshot")
    pos=8;data=bytearray();width=height=bpp=0;end=False
    while pos<len(image):
        require(pos+12<=len(image),"truncated PNG chunk")
        size,kind=struct.unpack_from(">I4s",image,pos);pos+=8
        require(pos+size+4<=len(image),"truncated PNG data")
        chunk=image[pos:pos+size];pos+=size
        require(zlib.crc32(kind+chunk)==struct.unpack_from(">I",image,pos)[0],"PNG CRC mismatch");pos+=4
        if not width:
            require(kind==b"IHDR" and size==13,"invalid PNG header")
            width,height,depth,ctype,compress,filtering,interlace=struct.unpack(">IIBBBBB",chunk)
            require(240<=width<=4096 and 400<=height<=8192 and width*height<=16_777_216 and depth==8 and ctype in (2,6)
                    and compress==filtering==interlace==0,"unsupported actual Android screenshot")
            bpp=3 if ctype==2 else 4
        elif kind==b"IHDR":raise ValueError("duplicate PNG header")
        elif kind==b"IDAT":data.extend(chunk)
        elif kind==b"IEND":
            require(size==0 and pos==len(image),"invalid PNG end")
            end=True;break
    require(end and data,"missing PNG image data")
    stride=width*bpp;expected=(stride+1)*height
    decoder=zlib.decompressobj()
    raw=decoder.decompress(data,expected+1)
    require(len(raw)==expected and decoder.eof and not decoder.unused_data and not decoder.unconsumed_tail,"invalid PNG pixels")
    require(all(raw[y*(stride+1)]<=4 for y in range(height)),"invalid PNG row filter")
    selected_y={int(height*f) for f in (.2,.3,.4,.5,.6,.7)}
    selected_x=[int(width*f)*bpp for f in (.05,.1,.15,.85,.9,.95)]
    prev=bytearray(stride);samples=[]
    for y in range(max(selected_y)+1):
        start=y*(stride+1);f=raw[start];row=bytearray(raw[start+1:start+1+stride])
        require(0<=f<=4,"invalid PNG filter")
        if f==1:
            for j in range(bpp,stride):row[j]=(row[j]+row[j-bpp])&255
        elif f==2:
            for j in range(stride):row[j]=(row[j]+prev[j])&255
        elif f==3:
            for j in range(stride):row[j]=(row[j]+((prev[j]+(row[j-bpp] if j>=bpp else 0))//2))&255
        elif f==4:
            for j in range(stride):
                a=row[j-bpp] if j>=bpp else 0;b=prev[j];c=prev[j-bpp] if j>=bpp else 0
                p=a+b-c;pa=abs(p-a);pb=abs(p-b);pc=abs(p-c)
                row[j]=(row[j]+(a if pa<=pb and pa<=pc else b if pb<=pc else c))&255
        if y in selected_y:
            for x in selected_x:
                if bpp==4:require(row[x+3]==255,"screenshot background must be opaque")
                samples.append(tuple(row[x:x+3]))
        prev=row
    return width,height,samples


def verify_theme(xml,image,expected):
    width,height,samples=png_samples(image)
    result=theme_node(xml,expected,width,height)
    # 75% of independent peripheral samples must actually show the requested
    # dark/light background. AX label alone can change before theme animation.
    good=sum(max(rgb)<=96 if expected==DARK_LABEL else min(rgb)>=160 for rgb in samples)
    require(good>=27,"actual screenshot does not show expected theme background")
    result.update({"sample_count":len(samples),"matching_background_samples":good,"width":width,"height":height})
    return result
